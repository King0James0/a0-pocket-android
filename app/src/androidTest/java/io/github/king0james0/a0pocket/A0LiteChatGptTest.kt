package io.github.king0james0.a0pocket

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.ChatGpt
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.LiteModel.Kind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * L6 below the screens: "Sign in with ChatGPT" on OpenAI's open-source track, against [StubModel.Auth] (no account of
 * James's, house rule 29; OpenAI names no test server). Registration, the ID token check, the sealed tokens, the model
 * list, A0 Lite turns on the plan with tools in a namespace while the hour-long token is renewed across both processes,
 * sign-out with revoke, and a returning sign-in. CONTROL: a wrong state, a bad signature or no plan scope keeps nothing.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteChatGptTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private lateinit var stub: StubModel
    private lateinit var http: OkHttpClient
    private lateinit var base: (Kind) -> String
    private lateinit var issuer: String
    private lateinit var inFront: suspend () -> Unit

    @Before fun setUp() {
        stub = StubModel()
        http = LiteModel.http; base = LiteModel.base; issuer = ChatGpt.auth
        LiteModel.http = stub.client()
        LiteModel.base = { stub.url }
        ChatGpt.auth = stub.base
        inFront = ChatGpt.inFront; ChatGpt.inFront = {}                // no screen in this test: the app counts as in front
        ConfigManager.commandMode = ConfigManager.CommandMode.FREE
        File(app.filesDir, A0Lite.TEST_CA).writeText(stub.caPem)
        File(A0Lite.root(app), "config.json").delete()
        File(A0Lite.root(app), ".env").delete()
        File(app.filesDir, "a0pocket_chatgpt.sealed").delete()
        ChatGpt.init(app)
        LiteModel.clear()
        shell("logcat -c")                                         // the log check is about this run only
    }

    @After fun tearDown() {
        runBlocking { LiteLink.restart() }
        LiteModel.clear()
        File(app.filesDir, "a0pocket_chatgpt.sealed").delete()
        ChatGpt.init(app)
        LiteModel.http = http; LiteModel.base = base; ChatGpt.auth = issuer; ChatGpt.inFront = inFront
        stub.close()
    }

    /**
     * R1, found on James's phone: the browser is in front when its answer reaches the app, and Android blocks the app's
     * network then ("could not reach auth.openai.com"). The code is exchanged only once the app is in front again.
     */
    @Test fun theCodeIsExchangedOnlyOnceTheAppIsInFront() = runBlocking {
        val front = CompletableDeferred<Unit>()
        ChatGpt.inFront = { front.await() }
        val a = ChatGpt.begin()
        val back = async(Dispatchers.IO) { ChatGpt.finish(a) }
        stub.auth.signIn(a.url)                                    // the browser's answer arrives; the app is not in front
        delay(3_000)
        assertTrue("a token was asked for while the app was in the background: ${stub.auth.access}", stub.auth.access.isEmpty())
        assertFalse("the sign-in ended while the app was in the background", back.isCompleted)
        front.complete(Unit)                                       // the person goes back to A0 Pocket
        assertTrue(withTimeout(30_000) { back.await() }.plan)
        assertEquals(1, stub.auth.access.size)
    }

    @Test fun signInTurnsOnThePlanRenewsAndSignsOut() = runBlocking {
        stub.auth.expiresIn = 60                                   // under 5 minutes: every access() renews (the rotation is tested)
        val a = ChatGpt.begin()
        val back = async(Dispatchers.IO) { ChatGpt.finish(a) }
        stub.auth.signIn(a.url)
        val account = back.await()
        val asked = stub.auth.asked.single()
        assertEquals(ChatGpt.NEW_CLIENT, asked["client_id"])
        assertEquals("A0 Pocket", asked["agent_name_hint"])
        assertTrue(asked.toString(), asked["ext_agent_host_id"]!!.startsWith("urn:uuid:"))
        assertTrue(asked["redirect_uri"]!!, Regex("""http://127\.0\.0\.1:\d+/auth/callback""").matches(asked["redirect_uri"]!!))
        assertEquals(ChatGpt.SCOPES, asked["scope"]); assertEquals("https://api.openai.com/v1", asked["resource"]); assertEquals("S256", asked["code_challenge_method"])
        assertEquals("oaiapp_stub", account.clientId); assertEquals("stub@example.com", account.email); assertTrue(account.signedIn)
        assertTrue("sealed, not plain", "chatgpt-" !in File(app.filesDir, "a0pocket_chatgpt.sealed").readText())

        assertEquals("only the listed models", listOf("stub-1"), LiteModel.models(Kind.CHATGPT, stub.url, ChatGpt.access()!!))

        LiteModel.save(LiteModel.Choice(Kind.CHATGPT, stub.url, "stub-1", ""))
        LiteLink.restart()
        val (id, first) = turn(null, "hello on the plan")
        assertTrue("the first turn: ${said(first)} ${errors(first)}", "var-hits=0" in said(first))
        val (_, second) = turn(id, "again on the plan")
        assertTrue("the second turn: ${said(second)} ${errors(second)}", "var-hits=0" in said(second))
        assertTrue("A0 Lite's requests carried plan tokens", stub.auth.bearers.isNotEmpty())
        assertEquals("issued at sign-in, renewed at Test and when the chat opened: ${stub.auth.access}", 3, stub.auth.access.size)
        assertEquals("every request used the token the app sent after A0 Lite started, not the one it started with",
            setOf(stub.auth.access.last()), stub.auth.bearers.toSet())
        assertTrue("no refresh used a rotated token (one renewal at a time): ${stub.auth.staleRefreshes}", stub.auth.staleRefreshes.isEmpty())
        stub.auth.planError = "429 Too Many Requests" to """{"error":{"code":"subscription_sharing_usage_limit_exceeded","message":"the stub's plan limit"}}"""
        val sent = stub.auth.bearers.size
        val (_, limited) = turn(id, "over the limit")
        stub.auth.planError = null
        assertTrue("the limit's sentence: ${errors(limited)}", "You reached the usage limit of your ChatGPT plan. Wait until it resets, or use another model." in errors(limited))
        assertEquals("a usage limit is not tried again", sent + 1, stub.auth.bearers.size)
        val tokens = stub.auth.access + "chatgpt-refresh-"
        val hits = app.dataDir.walk().filter { f -> f.isFile && f.length() < 50_000_000 && f.readBytes().toString(Charsets.ISO_8859_1).let { t -> tokens.any { it in t } } }.toList()
        assertTrue("no token in a file: $hits", hits.isEmpty())
        assertTrue("no token in the log", shell("logcat -d").let { log -> tokens.none { it in log } })

        assertTrue("revoked at OpenAI", ChatGpt.signOut())
        assertEquals(1, stub.auth.revoked.size)
        assertTrue(stub.auth.revoked.single().startsWith("chatgpt-refresh-"))
        val out = ChatGpt.account.value!!
        assertTrue("signed out", !out.signedIn); assertEquals("the registration stays", "oaiapp_stub", out.clientId)
        assertNull("no token after sign-out", ChatGpt.access())

        val again = ChatGpt.begin()
        val returning = stub.auth.authorize(again.url)
        again.server.close()
        assertEquals("a returning sign-in uses the issued client id", "oaiapp_stub", returning["client_id"])
        assertNull("no agent name on a returning sign-in", returning["agent_name_hint"])
        assertEquals("stub@example.com", returning["login_hint"])
        assertEquals("the same host id", asked["ext_agent_host_id"], returning["ext_agent_host_id"])
    }

    @Test fun wrongAnswersAreRefusedAndOnlyADeadSessionIsCleared() = runBlocking {
        suspend fun answer(prepare: () -> Unit = {}, query: (Map<String, String>) -> String): String {
            prepare()
            val a = ChatGpt.begin()
            val back = async(Dispatchers.IO) { runCatching { ChatGpt.finish(a) } }
            val asked = stub.auth.authorize(a.url)
            stub.auth.callback(asked, query(asked))
            return back.await().exceptionOrNull()?.message ?: "kept"
        }
        val ok = { asked: Map<String, String> -> "code=code-stub&state=${asked["state"]}&client_id=oaiapp_stub" }
        assertEquals("The sign-in answer did not match this sign-in. Try again.", answer { "code=code-stub&state=forged&client_id=oaiapp_stub" })
        assertEquals("ChatGPT plan use was not allowed. You can allow it in ChatGPT and sign in again.", answer { "error=access_denied&state=${it["state"]}" })
        assertEquals("The ID token's signature is wrong.", answer({ stub.auth.badSignature = true }, ok))
        stub.auth.badSignature = false
        assertNull("nothing kept after a wrong answer", ChatGpt.account.value)

        val noPlan = "ChatGPT plan use was not allowed in this sign-in. Press Continue with ChatGPT to allow it, or use an API key."
        val full = stub.auth.scope
        assertEquals(noPlan, answer({ stub.auth.scope = "email openid profile offline_access" }, ok))
        val kept = ChatGpt.account.value!!
        assertTrue("a sign-in without plan use is kept (errors-and-recovery): $kept", kept.signedIn && !kept.plan)
        assertEquals("and gives no token", noPlan, runCatching { ChatGpt.access() }.exceptionOrNull()?.message)
        stub.auth.scope = full; stub.auth.expiresIn = 60
        assertEquals("kept", answer(query = ok))
        assertEquals("the next sign-in asks for consent again", "consent", stub.auth.asked.last()["prompt"])
        assertEquals("with the issued client id", "oaiapp_stub", stub.auth.asked.last()["client_id"])

        stub.auth.refuseRefresh = "429 Too Many Requests"
        assertTrue(runCatching { ChatGpt.access() }.isFailure)
        assertTrue("a busy token endpoint keeps the sign-in", ChatGpt.account.value!!.signedIn)
        stub.auth.refuseRefresh = "400 Bad Request"
        assertEquals("Your ChatGPT sign-in has ended. Press Continue with ChatGPT to sign in again.", runCatching { ChatGpt.access() }.exceptionOrNull()?.message)
        assertTrue("a dead refresh token is cleared", !ChatGpt.account.value!!.signedIn)
    }

    private fun said(events: List<JsonObject>) = events.filter { it.str("event") == "say" }.joinToString("\n") { it.str("text").orEmpty() }
    private fun errors(events: List<JsonObject>) = events.filter { it.str("event") == "error" }.joinToString("\n") { it.str("text").orEmpty() }
    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }
}
