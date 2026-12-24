package io.github.king0james0.a0pocket

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.CommandMode
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import io.github.king0james0.a0pocket.ui.chats.LitePanel
import io.github.king0james0.a0pocket.ui.settings.Pictures
import io.github.king0james0.a0pocket.ui.theme.PocketTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** G1 and G2 on the pinned A0 Lite: real pictures from stubs of Google and OpenAI, the question before each, and the key's part of the page. */
@RunWith(AndroidJUnit4::class)
class A0LiteMakePictureTest {
    @get:Rule val ui = createComposeRule()
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private lateinit var stub: StubModel
    private lateinit var http: OkHttpClient
    private lateinit var base: (Kind) -> String
    private val folder = File(A0Lite.work(app), "pictures")

    @Before fun setUp() {
        stub = StubModel()
        http = LiteModel.http; base = LiteModel.base
        LiteModel.http = stub.client()
        LiteModel.base = { if (it == Kind.GEMINI) stub.url.removeSuffix("/v1") + "/v1beta" else stub.url }
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")              // the chat's own model has no picture key
        folder.deleteRecursively()
        runBlocking { LiteLink.restart() }
    }

    @After fun tearDown() {
        ConfigManager.commandMode = CommandMode.FREE
        LiteModel.clear()
        runBlocking { LiteLink.restart() }
        LiteModel.http = http; LiteModel.base = base
        stub.close()
    }

    private fun choice(kind: Kind) = LiteModel.Choice(kind, LiteModel.address(kind, "").getOrThrow(), "", StubModel.PLANTED)
    private fun key(kind: Kind, always: Kind? = null) = LiteModel.savePictures(LiteModel.Pictures(choice(kind), always))
    private fun output(events: List<JsonObject>) = events.filter { it.str("event") == "result" }.joinToString("\n") { it.str("output").orEmpty() }
    private fun asked() = stub.bodies.filter { "/images/" in it.first || it.first.endsWith(":generateContent") }
    private fun make(prompt: String, change: String = "") = """call make_picture {"prompt":"$prompt","change":"$change"}"""

    /** A turn whose one question gets [answer]; null = no question may come. */
    private suspend fun turn(chat: String?, text: String, answer: Boolean?): Pair<String, List<JsonObject>> = turn(chat, text) { events ->
        if (answer == null) return@turn
        withTimeout(60_000) { while (LiteLink.asks.value.isEmpty()) delay(50) }
        assertTrue("nothing is sent before the answer", asked().size == before)
        LiteLink.answer(LiteLink.asks.value.single(), answer)
    }.also { (_, events) -> assertEquals("questions", if (answer == null) 0 else 1, LiteLink.asks.value.size + events.count { it.str("event") == "ask" && LiteModel.pictures.value.always == null }) }
    private var before = 0

    @Test fun withoutAKeyThereIsNoTool() = runBlocking {
        turn(null, "hello")
        assertFalse("not offered: ${stub.bodies.last().second["tools"]}", "make_picture" in stub.bodies.first().second["tools"].toString())
        LiteModel.save(LiteModel.Choice(Kind.CHATGPT, stub.url, "stub-1", ""))
        assertNull("a ChatGPT plan makes no pictures", LiteModel.picturesBy())
    }

    @Test fun openAiMakesAndChangesAPictureAfterTheQuestion() = runBlocking {
        key(Kind.OPENAI)
        ConfigManager.commandMode = CommandMode.FREE                            // it asks in every mode
        val (chat, events) = turn(null, make("A red fox, oil painting"), true)
        val ask = events.single { it.str("event") == "ask" }
        assertEquals("A red fox, oil painting" to "OpenAI", ask.str("command") to ask.str("bill"))
        assertEquals("The picture is saved as pictures/A-red-fox-oil-painting.png. The chat shows it.", output(events))
        val (path, body) = asked().single()
        assertEquals("/v1/images/generations", path)
        assertEquals("A red fox, oil painting" to "gpt-image-2.6-flare", body.str("prompt") to body.str("model"))
        assertEquals("Bearer ${StubModel.PLANTED}", stub.heads.last { it.first == path }.second["authorization"])
        val file = File(folder, "A-red-fox-oil-painting.png")
        assertEquals(64, BitmapFactory.decodeFile(file.path).width)
        val reply = LiteBackend.history(chat).messages.last()
        assertEquals("shown also when the reply does not name it", "assistant" to listOf("pictures/A-red-fox-oil-painting.png"), reply.role to reply.attachments)

        before = asked().size
        val (_, second) = turn(chat, make("make it blue", "pictures/${file.name}"), true)
        assertEquals("The picture is saved as pictures/make-it-blue.png. The chat shows it.", output(second))
        val (edit, sent) = asked().last()
        assertEquals("/v1/images/edits", edit)
        assertTrue("the picture goes along", java.util.Base64.getEncoder().encodeToString(file.readBytes()) in sent["images"].toString())
        assertEquals("OpenAI keeps none", false, sent.bool("store"))

        val (_, shell) = turn(chat, "hello again", null)                        // the stub's command counts keys in the shell
        assertTrue(output(shell), StubModel.PLANTED !in output(shell))
        assertTrue("the key is in no file of the chat", File(A0Lite.chats(app), chat).walk().filter { it.isFile }.none { StubModel.PLANTED in it.readText() })
    }

    @Test fun noMeansNoAndPlanOnlyMakesNothing() = runBlocking {
        key(Kind.GEMINI)
        val (chat, events) = turn(null, make("a fox"), false)
        assertTrue(output(events), output(events).startsWith("The user said no to this picture."))
        ConfigManager.commandMode = CommandMode.PLAN
        val (_, plan) = turn(chat, make("a fox"), null)
        assertTrue(output(plan), output(plan).startsWith("Plan only is on"))
        assertTrue("nothing was sent", asked().isEmpty() && !folder.exists())
    }

    @Test fun googleMakesOneAndARefusalShowsItsSentence() = runBlocking {
        LiteModel.save(choice(Kind.GEMINI).copy(model = "stub-1"))              // a key the user gave for the chat is enough
        LiteModel.save(LiteModel.Choice(Kind.OWN, stub.url, "stub-1", ""))
        LiteLink.restart()
        val (chat, events) = turn(null, make("a fox"), true)
        assertEquals("The picture is saved as pictures/a-fox.png. The chat shows it.", output(events))
        assertEquals("/v1beta/models/gemini-nano-banana-3:generateContent", asked().single().first)
        assertEquals(StubModel.PLANTED, stub.heads.last { it.first.endsWith(":generateContent") }.second["x-goog-api-key"])
        before = 1
        val (_, refused) = turn(chat, make("a forbidden fox"), true)
        val why = "Google did not make the picture: the stub blocks this picture"
        assertEquals(why, output(refused))
        assertTrue("the user sees it: $refused", refused.any { it.str("event") == "error" && it.str("text") == why })
        key(Kind.OPENAI); LiteLink.restart(); before = 2
        assertEquals("OpenAI did not make the picture: the stub blocks this picture", output(turn(chat, make("a forbidden fox"), true).second))
    }

    @Test fun onlyAPictureOfTheWorkFolderCanBeChanged() = runBlocking<Unit> {
        key(Kind.GEMINI, always = Kind.GEMINI)
        val secret = File(app.filesDir, "secret.png").apply { writeText("private") }
        File(A0Lite.work(app), "notes.txt").writeText("milk")
        val link = File(A0Lite.work(app), "link.png").apply { delete() }
        java.nio.file.Files.createSymbolicLink(link.toPath(), secret.toPath())
        var chat: String? = null
        for (name in listOf("../secret.png", secret.path, "link.png", "gone.png")) {
            val (id, events) = turn(chat, make("blue", name), null)
            chat = id
            assertEquals("There is no picture $name in the work folder.", output(events))
        }
        assertEquals("Only a PNG, JPEG or WebP picture can be changed.", output(turn(chat, make("blue", "notes.txt"), null).second))
        assertTrue("nothing was sent", asked().isEmpty())
        link.delete(); secret.delete()
    }

    @Test fun stopCutsTheRequest() = runBlocking {
        key(Kind.OPENAI, always = Kind.OPENAI)
        val (_, events) = turn(null, make("this takes long")) {
            withTimeout(60_000) { while (asked().isEmpty()) delay(50) }
            assertFalse(stub.cut)
            LiteLink.stop(LiteLink.chat!!)
        }
        assertTrue("stopped", events.any { it.str("event") == "busy" && it.bool("stopped") == true })
        withTimeout(5_000) { while (!stub.cut) delay(50) }
        assertFalse(folder.exists())
    }

    /** The card in the chat: "Always allow" makes this one and asks no more, until "Ask again" on the page. */
    @Test fun alwaysAllowIsTakenBackOnThePage() {
        key(Kind.GEMINI)
        val chat = runBlocking { LiteBackend.send(null, make("a fox"), emptyList()).contextId }
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) { PocketTheme(dark = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) { LitePanel(chat, running = false); Pictures() }
            } }
        }
        fun see(text: String) = ui.waitUntil(30_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        fun done(n: Int) = ui.waitUntil(60_000) { !LiteLink.running(chat) && folder.list().orEmpty().size == n }
        see("Make this picture? Google bills it."); see("a fox"); see("No"); see("Make it"); picture("ask")
        ui.onNodeWithText("Always allow").performClick()
        done(1)
        see("Pictures are made without asking.")
        runBlocking { LiteBackend.send(chat, make("a cat"), emptyList()) }
        done(2)
        assertEquals("no question", 0, ui.onAllNodesWithText("Make this picture? Google bills it.").fetchSemanticsNodes().size)
        ui.onNodeWithText("Ask again").performScrollTo().performClick()
        runBlocking { LiteBackend.send(chat, make("a dog"), emptyList()) }
        see("Make this picture? Google bills it.")
        ui.onNodeWithText("No").performScrollTo().performClick()
        ui.waitUntil(30_000) { !LiteLink.running(chat) }
        done(2)
    }

    @Test fun thePageTestsKeepsAndRemovesTheKey() {
        ui.setContent { PocketTheme(dark = false) { Column(Modifier.verticalScroll(rememberScrollState())) { Pictures() } } }
        fun see(text: String) = ui.waitUntil(10_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
        tap("Test the key"); see("Paste the API key from Google.")
        tap("OpenAI")
        ui.onNode(hasSetTextAction()).performTextInput(StubModel.BAD_KEY)
        tap("Test the key"); see("OpenAI refused the key (401): the stub refused this key Check the key.")
        assertNull("a refused key is not kept", LiteModel.picturesBy())
        ui.onNode(hasSetTextAction()).performTextReplacement(StubModel.PLANTED)
        tap("Test the key"); see("PASS: OpenAI answered. A0 Lite can make pictures now."); see("In use: your OpenAI key.")
        assertEquals("kept", choice(Kind.OPENAI), LiteModel.picturesBy()); picture("page")
        tap("Remove the picture key"); see("The picture key is removed.")
        assertNull(LiteModel.picturesBy())
    }

    private fun picture(name: String) {
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        File(dir, "g-$name.png").outputStream().use { ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
