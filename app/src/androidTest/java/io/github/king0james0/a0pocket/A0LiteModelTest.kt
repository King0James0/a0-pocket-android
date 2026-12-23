package io.github.king0james0.a0pocket

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.LiteModel.Choice
import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import io.github.king0james0.a0pocket.python.PythonRuntime
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * L5 below the screens: "Test" asks each provider as A0 Lite does, a kept model runs a turn in A0 Lite with its key,
 * the key reaches no command, file or log, and Python refuses an http:// address. All against [StubModel] (house rule
 * 29). CONTROL: the planted key goes into config.json's `key` instead of the environment, and the file check fails.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteModelTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private lateinit var stub: StubModel
    private lateinit var http: OkHttpClient
    private lateinit var base: (Kind) -> String

    @Before fun setUp() {
        stub = StubModel()
        http = LiteModel.http
        base = LiteModel.base
        LiteModel.http = stub.client()
        LiteModel.base = { if (it == Kind.GEMINI) stub.url.removeSuffix("/v1") + "/v1beta" else stub.url }
        ConfigManager.commandMode = ConfigManager.CommandMode.FREE
        File(app.filesDir, A0Lite.TEST_CA).writeText(stub.caPem)
        File(A0Lite.root(app), "config.json").delete()
        File(A0Lite.root(app), ".env").delete()                      // Stage 8's tests keep their key in a file; L5 never does
        LiteModel.clear()
    }

    @After fun tearDown() {
        runBlocking { LiteLink.restart() }
        LiteModel.clear()
        LiteModel.http = http
        LiteModel.base = base
        stub.close()
    }

    private fun url(kind: Kind) = LiteModel.address(kind, stub.url).getOrThrow()

    @Test fun testAsksEachProviderAsA0LiteDoes() = runBlocking {
        for (kind in Kind.entries - Kind.CHATGPT - Kind.PHONE) {   // a plan signs in, no key: A0LiteChatGptTest; the phone's own has no Test
            stub.heads.clear()
            assertEquals(kind.label, listOf("stub-1"), LiteModel.models(kind, url(kind), "${StubModel.PLANTED}-${kind.id}"))
            val (path, h) = stub.heads.single()
            when (kind) {
                Kind.GEMINI -> { assertEquals("${StubModel.PLANTED}-gemini", h["x-goog-api-key"]); assertTrue(path, "/v1beta/models" in path); assertTrue("no bearer", h["authorization"] == null) }
                else -> assertEquals(kind.label, "Bearer ${StubModel.PLANTED}-${kind.id}", h["authorization"])
            }
            if (kind == Kind.CLAUDE) assertEquals(LiteModel.ANTHROPIC_VERSION, h["anthropic-version"])
        }
        val refused = runCatching { LiteModel.models(Kind.CLAUDE, url(Kind.CLAUDE), StubModel.BAD_KEY) }.exceptionOrNull()!!
        assertEquals("Claude refused the key (401): the stub refused this key Check the key.", LiteModel.problem(Kind.CLAUDE, url(Kind.CLAUDE), refused))
    }

    @Test fun eachProviderRunsATurnWithTheKeptKeyAndTheKeyGoesNowhereElse() = runBlocking {
        val replies = mapOf(Kind.CLAUDE to listOf("Claude stub answered"), Kind.GEMINI to listOf("Gemini stub answered"),
            Kind.GROK to listOf("The tool said"), Kind.OWN to listOf("The tool said"),
            Kind.OPENAI to listOf("The tool said", "env-hits=0", "proc-hits=0", "var-hits=0"))      // last: its bodies are checked below
        for ((kind, wanted) in replies) {
            stub.heads.clear(); stub.bodies.clear()
            LiteModel.save(Choice(kind, url(kind), "stub-1", StubModel.PLANTED))
            LiteLink.restart()
            val (_, events) = turn(null, "hello from the ${kind.label} test")
            for (reply in wanted) assertTrue("${kind.label}: $reply in ${said(events)} ${errors(events)}", reply in said(events))
            val sent = stub.heads.filter { (path, _) -> "/models" !in path || ":stream" in path }
            assertTrue("${kind.label} sent a model request", sent.isNotEmpty())
            for ((path, h) in sent) assertEquals("${kind.label} $path", StubModel.PLANTED, h["x-goog-api-key"] ?: h["authorization"]?.removePrefix("Bearer "))
        }
        val plugin = File(PythonRuntime.home(app), "app/a0lite/plugins/a0lite/anthropic/extensions/anthropic.py").readText()   // unpacked now
        assertTrue("the pinned plugin sends the same anthropic-version as Test", "\"anthropic-version\": \"${LiteModel.ANTHROPIC_VERSION}\"" in plugin)
        val asked = stub.bodies.map { it.second }                   // OpenAI's two requests, through responses.py
        assertEquals(listOf("/v1/responses", "/v1/responses"), stub.bodies.map { it.first })
        assertTrue("store false, tools one level up: ${asked[0]}", asked[0].toString().let { "\"store\":false" in it && "\"name\":\"terminal\"" in it })
        val second = asked[1].toString()
        assertTrue("the call and its output go back: $second", "\"type\":\"function_call\"" in second && "\"type\":\"function_call_output\"" in second && "call_r1" in second)

        val hits = app.dataDir.walk().filter { it.isFile && it.length() < 50_000_000 && StubModel.PLANTED in it.readBytes().toString(Charsets.ISO_8859_1) }.toList() +
            app.getExternalFilesDir(null)!!.walk().filter { it.isFile && StubModel.PLANTED in it.readBytes().toString(Charsets.ISO_8859_1) }.toList()
        assertTrue("the planted key is in no file: $hits", hits.isEmpty())
        assertTrue("the planted key is in no log", StubModel.PLANTED !in shell("logcat -d"))
    }

    /** U3: a chat goes on with another company's model: the next request has the words and the tool results so far. */
    @Test fun aChatGoesOnWithAnotherModel() = runBlocking {
        LiteModel.save(Choice(Kind.OPENAI, url(Kind.OPENAI), "stub-1", StubModel.PLANTED))
        LiteLink.restart()
        val (id, first) = turn(null, "remember the word zebra")
        assertTrue(said(first), "The tool said" in said(first))                 // with a tool call, kept as OpenAI sent it
        for (kind in listOf(Kind.CLAUDE, Kind.GEMINI, Kind.OWN, Kind.OPENAI)) {
            stub.bodies.clear()
            assertTrue(LiteLink.use(Choice(kind, url(kind), "stub-1", StubModel.PLANTED), id))
            val (same, events) = turn(id, "go on with ${kind.label}")
            assertEquals("the same chat", id, same)
            assertTrue("${kind.label}: ${errors(events)}", said(events).isNotEmpty() && errors(events).isEmpty())
            val asked = stub.bodies.first().second.toString()
            assertTrue("${kind.label} got the chat so far: $asked", "remember the word zebra" in asked && "env-hits=0" in asked)
        }
        val (_, slow) = turn(id, "slow please") {
            while (!LiteLink.running) kotlinx.coroutines.delay(50)
            assertTrue("a running turn keeps its model", !LiteLink.use(Choice(Kind.OWN, url(Kind.OWN), "other", ""), id))
            LiteLink.stop(id)
        }
        assertEquals("nothing else was put in use: $slow", "stub-1", LiteModel.saved.value?.model)
    }

    @Test fun pythonRefusesAnHttpAddressAndSaysWhatToDoWithNoModel() = runBlocking {
        LiteModel.save(Choice(Kind.OWN, "http://llm.example.com:9/v1", "stub-1", ""))   // past the page, straight into the store
        LiteLink.restart()
        val (_, refused) = turn(null, "hello")
        assertEquals(LiteModel.HTTP_REFUSED, errors(refused))
        assertTrue("nothing reached a model", stub.heads.isEmpty())

        LiteModel.clear()
        LiteLink.restart()                                  // config.json still names the removed model
        val (_, none) = turn(null, "hello")
        assertEquals("No model is set. Open Settings, then \"Model for A0 Lite\", and choose one.", errors(none))
    }

    private fun said(events: List<JsonObject>) = events.filter { it.str("event") == "say" }.joinToString("\n") { it.str("text").orEmpty() }
    private fun errors(events: List<JsonObject>) = events.filter { it.str("event") == "error" }.joinToString("\n") { it.str("text").orEmpty() }
    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }
}
