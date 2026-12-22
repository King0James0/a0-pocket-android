package io.github.king0james0.a0pocket

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.chats.Picked
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteFiles
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteMedia
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.LiteModel.Choice
import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M4, M5: what each kind of model gets for a video and a voice note, in the stub's log, and what the chat then holds.
 * `clip.mp4` is 10 s of ffmpeg's test picture with a tone, `tone.m4a` 3 s of the tone.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteMediaTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext.applicationContext
    private val stub = StubModel()
    private val http: OkHttpClient = LiteModel.http
    private val base: (Kind) -> String = LiteModel.base

    @Before fun setUp() {
        LiteModel.http = stub.client()
        LiteModel.base = { if (it == Kind.GEMINI) stub.url.removeSuffix("/v1") + "/v1beta" else stub.url }
        ConfigManager.commandMode = ConfigManager.CommandMode.FREE              // the stub's OpenAI answers with a command first
        File(app.filesDir, A0Lite.TEST_CA).writeText(stub.caPem)
        File(A0Lite.work(app), "uploads").deleteRecursively()
        File(app.cacheDir, "pictures").deleteRecursively()
        test.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.RECORD_AUDIO)
    }

    @After fun tearDown() {
        runBlocking { LiteLink.restart() }
        LiteModel.clear(); LiteModel.http = http; LiteModel.base = base
        stub.close()
    }

    private fun asset(name: String) = File(app.cacheDir, name).also { f -> test.context.assets.open(name).use { i -> f.outputStream().use(i::copyTo) } }

    /** Sends [file] to a model of this [kind]; the parts of the user's message as the model got them, and the chat's bubble. */
    private fun sent(kind: Kind, file: File, text: String = "") = runBlocking {
        LiteModel.save(Choice(kind, LiteModel.address(kind, stub.url).getOrThrow(), "stub-1", StubModel.PLANTED))
        LiteLink.restart(); stub.bodies.clear(); stub.sounds.clear()
        val name = LiteFiles.add(app, Picked(Uri.fromFile(file), file.name, null)) { _, _ -> }
        val id = LiteBackend.send(null, text, listOf(name)).contextId
        withTimeout(60_000) { while (stub.bodies.isEmpty() || LiteBackend.history(id).messages.none { it.role == "assistant" }) delay(200) }
        val (path, body) = stub.bodies.first()
        val message = body[if (path.endsWith("/responses")) "input" else if (kind == Kind.GEMINI) "contents" else "messages"]!!.jsonArray
            .map { it.jsonObject }.last { it.str("role") == "user" }
        val parts = when (val c = message["parts"] ?: message["content"]) { is JsonArray -> c.map { it.jsonObject }; else -> listOf(JsonObject(mapOf("text" to c!!))) }
        parts to LiteBackend.history(id).messages.first { it.role == "user" }
    }

    private fun inline(part: JsonObject) = part["inlineData"]?.jsonObject?.let { it.str("mimeType") to Base64.decode(it.str("data"), Base64.DEFAULT) }

    @Test fun geminiGetsTheVideoAndTheRecordingThemselves() {
        for ((name, type) in listOf("clip.mp4" to "video/mp4", "tone.m4a" to "audio/m4a")) {
            val file = asset(name)
            val (parts, bubble) = sent(Kind.GEMINI, file, "what is this?")
            val got = parts.mapNotNull(::inline)
            assertEquals(name, listOf(type), got.map { it.first })
            assertArrayEquals("$name, byte for byte", file.readBytes(), got.single().second)
            assertEquals("what is this?", bubble.content)
            assertEquals(listOf("uploads/$name"), bubble.attachments)
        }
        assertEquals("nothing is written out", 0, stub.sounds.size)
    }

    @Test fun otherModelsGetPicturesOfAVideoAndItsSoundAsText() {
        val (parts, bubble) = sent(Kind.OPENAI, asset("clip.mp4"), "what is this?")
        val pictures = parts.mapNotNull { it.str("image_url") }.map { Base64.decode(it.substringAfter("base64,"), Base64.DEFAULT) }
        assertEquals("one picture every 2 s", 5, pictures.size)
        assertEquals("768 px wide", 768, pictures.maxOf { BitmapFactory.decodeByteArray(it, 0, it.size).width })
        assertEquals("the pictures differ", 5, pictures.map { it.contentHashCode() }.distinct().size)
        assertEquals("what is this?\n\n(video: 5 pictures from it, and its sound as text)\nbuy milk and eggs", bubble.content)
        assertEquals(listOf("uploads/clip.mp4"), bubble.attachments)
        assertEquals("written out once", 1, stub.sounds.size)
        assertEquals("no copy stays behind", 0, File(app.cacheDir, "pictures").list().orEmpty().size)
    }

    @Test fun openAiWritesOutARecordingOnce() {
        val file = asset("tone.m4a")
        val (parts, bubble) = sent(Kind.OPENAI, file)
        assertEquals("(voice note, written out by OpenAI)\nbuy milk and eggs", bubble.content)
        assertEquals(listOf("uploads/tone.m4a"), bubble.attachments)
        assertTrue("no part but text: $parts", parts.none { it.str("image_url") != null })
        val form = stub.sounds.single().toString(Charsets.ISO_8859_1)
        assertTrue("the model is named", "gpt-transcribe" in form)
        assertTrue("the recording as it is", file.readBytes().toString(Charsets.ISO_8859_1) in form)
        assertEquals("Bearer ${StubModel.PLANTED}", stub.heads.single { it.first.endsWith("/audio/transcriptions") }.second["authorization"])
    }

    @Test fun aModelThatCannotHearGetsThePhonesWordsOrTheSentence() {
        val (_, bubble) = sent(Kind.CLAUDE, asset("tone.m4a"))
        assertTrue("a tone has no words: ${bubble.content}", bubble.content in listOf(LiteMedia.NO_WORDS, LiteMedia.NO_SPEECH))
        assertEquals(listOf("uploads/tone.m4a"), bubble.attachments)
        assertEquals("OpenAI is not asked", 0, stub.sounds.size)
    }

    /** Runs only with a spoken recording put there first: `adb push speech.m4a /sdcard/Android/data/<app>/files/`. */
    @Test fun thePhonesSpeechServiceWritesOutSpeech() {
        val speech = File(app.getExternalFilesDir(null), "speech.m4a")
        assumeTrue("no spoken recording on this phone", speech.isFile)
        val (_, bubble) = sent(Kind.CLAUDE, speech)
        println("speech: ${bubble.content}")
        assertTrue("both sentences: ${bubble.content}", "milk" in bubble.content && "bank" in bubble.content && bubble.content.startsWith("(voice note, written out by this phone's speech service)\n"))
    }
}
