package io.github.king0james0.a0pocket

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.python.PythonRuntime
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

/**
 * L2 and L3 below the screens: the pinned A0 Lite runs in the app's `:a0lite` process with the ONE bridge file,
 * against a throwaway HTTPS model ([StubModel]). Its CONTROL: a hook the pinned release lacks, a shell that does not
 * start, or a key that reaches the shell fails the check that names it.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val key = "sk-throwaway-${System.nanoTime()}"
    private lateinit var stub: StubModel

    @Before fun setUp() {
        stub = StubModel()
        setUpLite(app, stub, key)
    }

    @After fun tearDown() {
        stub.close()
    }

    @Test fun a0LiteRunsACommandInAndroidsShell() = runBlocking {
        File(A0Lite.work(app), "marker-a0lite-l2.txt").writeText("l2")
        val (id, events) = turn(null, "list the files here")
        val output = events.filter { it.str("event") == "result" }.joinToString("\n") { it.str("output").orEmpty() }
        assertTrue("the listing came back: $output", "marker-a0lite-l2.txt" in output)
        assertTrue("the key is not in the shell: $output", "key-lines=0" in output)
        assertTrue("no typed script line in the output: $output", "cache/a0lite-" !in output && ".sh" !in output)
        assertTrue("the model got the key", stub.requests.any { it.auth == "Bearer $key" })
        val kinds = events.mapNotNull { it.str("event") }
        assertTrue("every piece came: $kinds", listOf("busy", "state", "tool", "result", "delta", "say", "count").all { it in kinds })
        assertTrue("Thinking came: $kinds", events.any { it.str("event") == "state" && it.str("text") == "Thinking" })
        val chat = File(A0Lite.chats(app), id)
        assertTrue("the chat is saved in the app's folder", File(chat, "meta.json").isFile && File(chat, "messages.jsonl").isFile)
        assertTrue("the session socket is in the app's folder", File(A0Lite.run(app), "$id.sock").exists())
        val shown = LiteBackend.history(id).messages
        assertEquals("the chat as bubbles, no command (R8)", listOf("user", "assistant"), shown.map { it.role })
        assertTrue("the reply (which quotes the output) is the second bubble", shown[1].content.startsWith("The tool said"))
        assertTrue("the list shows the chat", LiteLink.chats().any { it.id == id && it.name == "list the files here" })
    }

    /** R5 (James's phone: no tool could fetch the web): `python3` in A0 Lite's shell is the app's own Python, with https. */
    @Test fun python3RunsInTheShellAndFetchesOverHttps() = runBlocking {
        val (_, events) = turn(null, "run python")
        val output = events.filter { it.str("event") == "result" }.joinToString("\n") { it.str("output").orEmpty() }
        assertTrue("python3 is on the shell's PATH, in the app's folder: $output", "/a0lite/bin/python3" in output)
        assertTrue("python3 ran: $output", "py-ok 3.14" in output)
        assertTrue("it fetched the stub over https: $output", "stub-1" in output)
        val system = stub.bodies.first().second["messages"]!!.jsonArray.first().jsonObject["content"].toString()
        assertTrue("the model is told about python3 before its first command: $system", "python3 is the app's own Python" in system)
    }

    @Test fun a0LiteFilesAreThePinnedRelease() = runBlocking {
        turn(null, "list the files here")                // A0 Lite has run, so Python wrote what it writes
        val python = PythonRuntime.home(app)
        val tree = File(python, "app/a0lite")
        val pinned = File(python, "app/a0lite.sha256").readLines().filter { it.isNotBlank() }.associate { it.substring(66) to it.substring(0, 64) }
        val found = tree.walkTopDown().filter { it.isFile && "/__pycache__/" !in it.path }
            .associate { it.relativeTo(tree).invariantSeparatorsPath to sha256(it) }
        assertEquals("A0 Lite's files are byte-equal to the pinned release", pinned, found)
        val extensions = File(A0Lite.root(app), "extensions").listFiles { f -> f.isFile }.orEmpty().map { it.name }
        assertEquals("the app's own extensions are the only files between A0 Lite and the app",
            listOf("browse.py", "claude.py", "faults.py", "gemini.py", "helper.py", "pictures.py", "pocket.py", "remember.py", "responses.py", "search.py", "short.py", "web.py"), extensions.sorted())
        for (name in extensions) assertEquals("$name is the app's own", sha256(File(python, "app/$name")), sha256(File(A0Lite.root(app), "extensions/$name")))
    }

    @Test fun stopEndsATurnAndTheNextOneWorks() = runBlocking {
        val events = mutableListOf<JsonObject>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { LiteLink.events.collect { events += it } }
        val id = LiteBackend.send(null, "slow please", emptyList()).contextId
        LiteBackend.history(id)                                    // 0.19.0 saves the chat a moment later: it must not be "gone"
        assertEquals("CONTROL: a chat that is not there is", "chat_not_found",
            (runCatching { LiteBackend.history("no-such-chat") }.exceptionOrNull() as? io.github.king0james0.a0pocket.api.PocketApiException)?.code)
        withTimeout(60_000) { while (events.none { it.str("event") == "delta" }) delay(50) }
        val began = System.currentTimeMillis()
        LiteBackend.stop(id)
        withTimeout(10_000) { while (events.none { it.str("event") == "busy" && it.bool("running") == false }) delay(50) }
        job.cancel()
        val pieces = events.count { it.str("event") == "delta" }
        assertTrue("Stop ended the reply: $pieces of 40 pieces", pieces < 40)
        assertTrue("the turn says it was stopped", events.any { it.str("event") == "busy" && it.bool("stopped") == true })
        assertTrue("Stop took ${System.currentTimeMillis() - began} ms", System.currentTimeMillis() - began < 5_000)
        val (_, next) = turn(id, "list the files here")
        assertTrue("the next turn works", next.any { it.str("event") == "say" })
    }

    @Test fun aReopenedChatGoesOnFromItsMessages() = runBlocking {
        val (first, _) = turn(null, "list the files here")
        val kept = A0Lite.messages(File(A0Lite.chats(app), "$first/messages.jsonl").readLines()).size
        val (second, _) = turn(null, "list the files here")
        assertTrue("a new chat is another chat", second != first)
        val before = stub.requests.size
        turn(first, "list the files here")
        val resumed = stub.requests[before]
        assertTrue("the resumed chat sent its old messages: ${resumed.messages}", resumed.messages > kept + 1)
        assertEquals("both user messages are in the chat", 2,
            LiteBackend.history(first).messages.count { it.role == "user" })
        assertTrue("both chats are in the list", LiteLink.chats().map { it.id }.containsAll(listOf(first, second)))
    }

    /** X2: a new chat that was opened early (LiteLink.warm) is the one the first message goes to; it does not start twice. */
    @Test fun aNewChatOpenedEarlyIsUsedAndOnlyOnce() = runBlocking {
        val early = LiteLink.open(null)
        assertEquals("a second look opens nothing new", early, LiteLink.open(null))
        assertTrue("an empty chat is not in the list", LiteLink.chats().none { it.id == early })
        val (first, _) = turn(null, "list the files here")
        assertEquals("the message goes there", early, first)
        assertTrue("the next new chat is another one", LiteLink.open(null) != first)
        LiteLink.restart()                                 // an unused chat would serve the next test with this one's model
    }

    /**
     * James's phone, 2026-12-22: the phone model refused a chat that was too long for it, in raw JSON. A file of this test's
     * own tells pocket.py that the stub is such a model.
     */
    @Test fun aSmallModelGetsWhatItCanHoldAndTheChatStaysWhole() = runBlocking {
        val small = File(A0Lite.root(app), "extensions/zz_small.py").apply { parentFile!!.mkdirs() }
        val long = "remember this: " + "a word or two ".repeat(700)                       // about 4,900 of the stub's tokens
        try {
            stub.window = 8192
            LiteLink.restart()
            val (_, plain) = turn(null, long + long)
            val said = plain.first { it.str("event") == "error" }.str("text").orEmpty()
            assertTrue("CONTROL: any other model gets it whole: $said", "exceeds the available context size" in said)
            small.writeText("from extensions import pocket\npocket.WINDOW = 8192\n")
            LiteLink.restart()
            val (id, _) = turn(null, long)
            val (_, second) = turn(id, "$long again")
            assertTrue("$second", second.any { it.str("event") == "say" } && second.none { it.str("event") == "error" })
            val shown = LiteBackend.history(id).messages.filter { it.role == "user" }.map { it.content }
            assertEquals("the screen keeps every word", listOf(long.trim(), "$long again"), shown.map { it.trim() })
            stub.window = 50                                                             // nothing fits, however short
            val (_, third) = turn(id, "one more")
            assertEquals("This is too long for the model on this phone. Start a new chat, or use another model.", third.first { it.str("event") == "error" }.str("text"))
        } finally {
            small.delete()
            LiteLink.restart()
        }
    }

    @Test fun anErrorComesAsASentence() = runBlocking {
        val (_, events) = turn(null, "fail please")
        val error = events.firstOrNull { it.str("event") == "error" }?.str("text").orEmpty()
        assertTrue("the error is a sentence: $error", "400" in error && "the stub refused this" in error)
    }
}

/**
 * One turn: the chat [chat] (null: a new one) gets [text]; the bridge's events until the turn ends. [during] runs
 * once the turn has begun (a test answers a command there).
 */
suspend fun turn(chat: String?, text: String, during: suspend (List<JsonObject>) -> Unit = {}): Pair<String, List<JsonObject>> =
    kotlinx.coroutines.coroutineScope {
        val events = java.util.Collections.synchronizedList(mutableListOf<JsonObject>())
        val job = launch(start = CoroutineStart.UNDISPATCHED) { LiteLink.events.collect { events += it } }
        val id = LiteBackend.send(chat, text, emptyList()).contextId
        during(events)
        withTimeout(120_000) {
            while (events.toList().none { it.str("event") == "busy" && it.bool("running") == false }) delay(100)
        }
        delay(1_000)                                     // an error is written after the turn has ended
        job.cancel()
        id to events.toList()
    }

/** The throwaway model for A0 Lite: its certificate authority (debug builds only), the provider, a test key. Commands run unrestricted. */
fun setUpLite(app: Context, stub: StubModel, key: String) {
    ConfigManager.commandMode = ConfigManager.CommandMode.FREE
    LiteModel.clear()                                    // a model kept by the setup page (L5) would win over this config
    File(app.filesDir, A0Lite.TEST_CA).writeText(stub.caPem)
    val root = A0Lite.root(app).apply { mkdirs() }
    File(root, "config.json").writeText("""{"provider": "stub", "model": "stub-1", "providers": {"stub": {"title": "Stub", "url": "${stub.url}"}}}""")
    File(root, ".env").writeText("STUB_API_KEY=$key\n")
    A0Lite.work(app).mkdirs()
}

fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
