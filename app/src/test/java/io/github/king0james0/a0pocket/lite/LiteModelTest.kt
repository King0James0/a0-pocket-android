package io.github.king0james0.a0pocket.lite

import io.github.king0james0.a0pocket.lite.LiteModel.Choice
import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import io.github.king0james0.a0pocket.pairing.MemoryPrefs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.UnknownHostException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** L5 on the JVM: the kept choice, the config A0 Lite gets, the http refusal, and what "Test" reads and says. */
class LiteModelTest {
    private val file = MemoryPrefs()
    private var key: SecretKey? = null

    @Before fun on() {
        LiteModel.secret = { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } }
        LiteModel.dropSecret = { key = null }
        LiteModel.init(file)
    }

    @Test
    fun aSavedChoiceComesBackSealedAndRemoveKeyDropsIt() {
        val c = Choice(Kind.CLAUDE, Kind.CLAUDE.url, "claude-test", "sk-ant-planted-1234")
        LiteModel.save(c)
        val sealed = file.values.values.single() as String
        assertTrue("sealed, not plain", "planted" !in sealed && "claude-test" !in sealed)
        LiteModel.init(file)                                       // a cold start
        assertEquals(c, LiteModel.saved.value)
        LiteModel.clear()
        LiteModel.init(file)
        assertNull(LiteModel.saved.value)
        assertNull("its Keystore key went too", key)
    }

    /** U3: one choice of each kind stays set up, and the one chosen last is in use. */
    @Test
    fun severalModelsStaySetUpAndOneIsInUse() {
        val claude = Choice(Kind.CLAUDE, Kind.CLAUDE.url, "c", "k1")
        val own = Choice(Kind.OWN, "https://llm.example.com/v1", "o", "k2", "cert")
        LiteModel.save(own)
        LiteModel.save(claude)
        LiteModel.init(file)                                       // a cold start
        assertEquals(claude, LiteModel.saved.value)
        assertEquals("in the page's order", listOf(claude, own), LiteModel.kept.value)
        LiteModel.save(own.copy(model = "o2"))                     // another model of the same kind takes its place
        assertEquals(listOf(claude, own.copy(model = "o2")), LiteModel.kept.value)
        LiteModel.remove(Kind.CLAUDE)
        assertEquals("the one in use stays", "o2", LiteModel.saved.value?.model)
        LiteModel.save(claude)
        LiteModel.remove(Kind.CLAUDE)
        LiteModel.init(file)
        assertNull("no other one is put in use by itself", LiteModel.saved.value)
        assertEquals(listOf(own.copy(model = "o2")), LiteModel.kept.value)
        LiteModel.remove(Kind.OWN)
        assertTrue("the last one takes the sealed text and the key with it", file.values.isEmpty() && key == null)
    }

    /** G1: whose key makes pictures, and that the picture key outlives the chat's models and goes with its Keystore key. */
    @Test
    fun thePictureKeyIsItsOwnElseTheChatsElseAKeptOne() {
        val plan = Choice(Kind.CHATGPT, Kind.CHATGPT.url, "m", "")
        val claude = Choice(Kind.CLAUDE, Kind.CLAUDE.url, "c", "k1")
        val openai = Choice(Kind.OPENAI, Kind.OPENAI.url, "o", "k2")
        val google = Choice(Kind.GEMINI, Kind.GEMINI.url, "", "k3-planted")
        LiteModel.save(claude); LiteModel.save(plan)
        assertNull("neither a plan nor Claude makes pictures", LiteModel.picturesBy())
        LiteModel.save(openai); LiteModel.save(plan)
        assertEquals("a kept key is enough", openai, LiteModel.picturesBy())
        LiteModel.savePictures(LiteModel.Pictures(google, always = Kind.GEMINI))
        assertTrue("sealed", "planted" !in file.values.values.single() as String)
        LiteModel.save(claude)                                     // another change of the models leaves it alone
        LiteModel.init(file)                                       // a cold start
        assertEquals(LiteModel.Pictures(google, Kind.GEMINI), LiteModel.pictures.value)
        assertEquals("its own comes first", google, LiteModel.picturesBy())
        for (kind in listOf(Kind.CLAUDE, Kind.CHATGPT, Kind.OPENAI)) LiteModel.remove(kind)
        LiteModel.init(file)
        assertEquals("the last model takes it not along", google, LiteModel.picturesBy())
        LiteModel.savePictures(LiteModel.Pictures())
        assertTrue("the last key takes the sealed text and the Keystore key with it", file.values.isEmpty() && key == null)
    }

    /** What 0.3.1 kept: one bare choice. An update must not ask the user for the key again. */
    @Test
    fun theChoiceOfAnOlderVersionStays() {
        val old = """{"kind":"OPENAI","url":"https://api.openai.com/v1","model":"m","key":"k","cert":""}"""
        file.edit().putString("sealed", io.github.king0james0.a0pocket.util.Sealed.seal(old, LiteModel.secret())).commit()
        LiteModel.init(file)
        val c = Choice(Kind.OPENAI, Kind.OPENAI.url, "m", "k")
        assertEquals(c, LiteModel.saved.value)
        assertEquals(listOf(c), LiteModel.kept.value)
    }

    @Test
    fun theConfigNamesProviderModelAndAddressButNeverTheKey() {
        val start = Json.parseToJsonElement("""{"plugins": {"a0lite/codex": false}, "providers": {"openai": {"title": "OpenAI API"}}}""").jsonObject
        val openai = LiteModel.configure(start, Choice(Kind.OPENAI, "https://api.openai.com/v1", "gpt-test", "sk-planted"))
        assertEquals("openai", openai.s("provider"))
        assertEquals("gpt-test", openai.s("model"))
        val entry = openai["providers"]!!.jsonObject["openai"]!!.jsonObject
        assertEquals("responses", entry.s("api"))                 // P-1 = A
        assertEquals("OpenAI API", entry.s("title"))              // what was there stays
        assertEquals(false.toString(), openai["plugins"]!!.jsonObject["a0lite/codex"].toString())
        assertTrue("planted" !in openai.toString())
        val own = LiteModel.configure(JsonObject(emptyMap()), Choice(Kind.OWN, "https://llm.example.com/v1", "m", ""))
        assertEquals("https://llm.example.com/v1", own["providers"]!!.jsonObject["own"]!!.jsonObject.s("url"))
        assertEquals("OWN_API_KEY", Kind.OWN.variable)
        assertEquals("ANTHROPIC_API_KEY", Kind.CLAUDE.variable)
    }

    @Test
    fun anOwnServerIsHttpsOnlyWithTheFixSentence() {
        assertEquals(LiteModel.HTTP_REFUSED, LiteModel.address(Kind.OWN, "http://llm.example.com:8000/v1").exceptionOrNull()?.message)
        assertEquals("https://llm.example.com/v1", LiteModel.address(Kind.OWN, "llm.example.com/v1/").getOrThrow())
        assertTrue(LiteModel.address(Kind.OWN, " ").isFailure)
        assertEquals(Kind.GROK.url, LiteModel.address(Kind.GROK, "http://ignored").getOrThrow())
    }

    /** X1: http only for this phone itself, and the bridge agrees on each address. */
    @Test
    fun aModelServerOnThisPhoneMayBeHttp() {
        val pocket = File("src/main/python-app/pocket.py").readText()
        val python = Regex(Regex("""LOCAL = re\.compile\(r"(.*?)"\)""").find(pocket)!!.groupValues[1])
        for (url in listOf("http://127.0.0.1:8080/v1", "http://127.0.0.1", "https://127.0.0.1:8443/v1")) {
            assertEquals(url, LiteModel.address(Kind.OWN, " $url/ ").getOrThrow())
            assertTrue(url, url.startsWith("https://") || python.matchesAt(url, 0))
        }
        for (url in listOf("http://llm.example.com:8080/v1","http://127.0.0.1.example.com/v1", "http://127.0.0.1@example.com/v1",
            "http://127.0.0.10:80", "http://127.0.0.1:80@example.com/")) {
            assertEquals(url, LiteModel.HTTP_REFUSED, LiteModel.address(Kind.OWN, url).exceptionOrNull()?.message)
            assertTrue(url, !LiteModel.isLocalHttp(url) && !python.matchesAt(url, 0))
        }
        for (url in listOf("http://localhost:8080/v1", "https://localhost", "localhost:8080"))
            assertEquals(url, LiteModel.NOT_LOCALHOST, LiteModel.address(Kind.OWN, url).exceptionOrNull()?.message)
        assertTrue("the same sentence for a changed certificate", "CHANGED = \"${LiteModel.CHANGED_CERT}\"" in pocket)
        assertEquals("BA:78:16:BF", LiteModel.fingerprint(java.util.Base64.getEncoder().encodeToString("abc".toByteArray())).take(11))
        assertEquals(LiteModel.NOBODY, LiteModel.problem(Kind.OWN, "https://127.0.0.1:9/v1", java.net.ConnectException("refused")))
    }

    @Test
    fun pythonRefusesWithTheSameSentence() {
        val pocket = File("src/main/python-app/pocket.py").readText()
        val python = Regex("""HTTP = \("(.*?)"\s*#[^\n]*\n\s*"(.*?)"\)""").find(pocket)!!.groupValues.let { it[1] + it[2] }
        assertEquals(LiteModel.HTTP_REFUSED, python)
    }

    @Test
    fun testReadsEachListShapeAndTheProvidersOwnError() {
        assertEquals(listOf("a-1", "b-2"), LiteModel.names(Kind.OPENAI, """{"data": [{"id": "b-2"}, {"id": "a-1"}]}"""))
        val gemini = """{"models": [{"name": "models/g-1", "supportedGenerationMethods": ["generateContent"]},
            {"name": "models/embed", "supportedGenerationMethods": ["embedContent"]}]}"""
        assertEquals(listOf("g-1"), LiteModel.names(Kind.GEMINI, gemini))
        val plan = """{"models": [{"slug": "z-1", "visibility": "list"}, {"slug": "hidden", "visibility": "hide"}, {"slug": "a-1", "visibility": "list"}]}"""
        assertEquals("a ChatGPT plan: the listed slugs, in the server's order", listOf("z-1", "a-1"), LiteModel.names(Kind.CHATGPT, plan))
        assertEquals("invalid x-api-key", LiteModel.said("""{"type": "error", "error": {"type": "authentication_error", "message": "invalid x-api-key"}}"""))
        assertEquals("Incorrect API key", LiteModel.said("""{"error": "Incorrect API key"}"""))
        assertEquals("Claude refused the key (401): invalid x-api-key Check the key.",
            LiteModel.problem(Kind.CLAUDE, Kind.CLAUDE.url, LiteModel.Refused(401, "invalid x-api-key")))
        assertEquals("The phone could not reach api.x.ai. Check the address and the phone's network.",
            LiteModel.problem(Kind.GROK, Kind.GROK.url, UnknownHostException("api.x.ai")))
        assertEquals("the system's reason is named (R1: a sign-in failed with only \"could not reach\")",
            "The phone could not reach auth.openai.com (connect failed: EPERM (Operation not permitted)). Check the address and the phone's network.",
            LiteModel.problem(Kind.CHATGPT, "https://auth.openai.com", java.net.ConnectException("connect failed: EPERM (Operation not permitted)")))
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
}
