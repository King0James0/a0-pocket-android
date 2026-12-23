package io.github.king0james0.a0pocket

import android.graphics.Bitmap
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.lite.PhoneModel
import io.github.king0james0.a0pocket.python.PythonRuntime
import io.github.king0james0.a0pocket.ui.settings.LiteModelScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Base64

/**
 * X1 on the real model page: a model server on this phone with a certificate of its own, one with plain http, and none.
 * No test certificate is in any store here ([A0Lite.TEST_CA] is removed), so what is trusted is trusted by the pin.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteLocalServerTest {
    @get:Rule val ui = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val stubs = mutableListOf<StubModel>()

    @Before fun setUp() {
        File(app.filesDir, A0Lite.TEST_CA).delete()
        File(A0Lite.root(app), "config.json").delete()
        File(A0Lite.root(app), ".env").delete()
        LiteModel.clear()
        ConfigManager.commandMode = ConfigManager.CommandMode.FREE
        ChatsHub.store                                                             // it keeps a turn's error for the chat
        runBlocking { LiteLink.restart() }
        ui.setContent { LiteModelScreen(onBack = {}) }
        ui.onNodeWithText("Own server").performScrollTo().performClick()
    }

    @After fun tearDown() {
        runBlocking { LiteLink.restart() }
        LiteModel.clear()
        stubs.forEach { it.close() }
    }

    private fun server(own: ThrowawayCa.Issued? = null, plain: Boolean = false, at: Int = 0) = StubModel(own = own, plain = plain, at = at).also { stubs += it }
    private fun count(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size
    private fun see(text: String) {
        val why = runCatching { ui.waitUntil(30_000) { count(text) > 0 } }.exceptionOrNull() ?: return
        shot("failed")
        throw AssertionError("not seen: $text", why)
    }
    private fun tap(text: String) { ui.onNodeWithText(text).performScrollTo().performClick(); ui.waitForIdle() }
    private fun test(address: String) { ui.onNodeWithText("Address").performScrollTo().performTextReplacement(address); tap("Test") }
    private fun shot(name: String) {
        ui.waitForIdle()
        val dir = File(app.getExternalFilesDir(null), "s8").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { b -> File(dir, "x-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** One turn of A0 Lite with the kept model: the reply, or the sentence that says why there is none. */
    private fun turn(): String = runBlocking {
        val id = LiteBackend.send(null, "hello", emptyList()).contextId
        withTimeout(60_000) {
            while (true) {
                val h = LiteBackend.history(id)
                h.error?.let { return@withTimeout it }
                h.messages.lastOrNull()?.takeIf { it.role == "assistant" && !LiteLink.running }?.let { return@withTimeout it.content }
                delay(200)
            }
            @Suppress("UNREACHABLE_CODE") ""
        }
    }
    private fun fingerprint(c: ThrowawayCa.Issued) = LiteModel.fingerprint(Base64.getEncoder().encodeToString(c.certificate.encoded))

    @Test fun aCertificateOfItsOwnIsTrustedOnTheUsersWordAndAChangedOneIsNot() {
        val first = ThrowawayCa.selfSigned()
        val stub = server(first)
        test(stub.url)
        see(LiteModel.OWN_CERT); see(fingerprint(first)); shot("1-own-certificate")
        assertTrue("nothing was sent before the user's word", stub.heads.isEmpty())
        tap("Trust this certificate")
        see("PASS: Own server answered. Model: stub-1."); tap("Save"); see("Saved."); shot("2-trusted")
        assertTrue(turn().startsWith("The tool said"))
        val store = File(PythonRuntime.home(app), "cacerts.pem").readText().filterNot { it.isWhitespace() }
        assertTrue("the pin is in no store", Base64.getEncoder().encodeToString(first.certificate.encoded) !in store)

        stub.close()                                                               // CONTROL: another certificate at the same address
        val second = ThrowawayCa.selfSigned()
        val changed = server(second, at = stub.port)
        runBlocking { LiteLink.restart() }
        val said = turn()
        assertTrue(said, LiteModel.CHANGED_CERT in said)
        assertTrue("it tries again and again", LiteLink.running)
        runBlocking { LiteLink.restart() }                                         // a new setting ends that: it is most often the repair
        assertTrue("the chat with the old setting ended", !LiteLink.running)
        tap("Test")
        see(LiteModel.CHANGED_CERT); see(fingerprint(second)); shot("3-changed")
        // the bridge connects, sees the other certificate and hangs up: a connection with no request in it
        assertEquals("neither the key nor a message went out", emptyList<Any>(), changed.heads.filter { it.first.isNotEmpty() || it.second.isNotEmpty() })
        assertTrue(changed.bodies.isEmpty() && changed.requests.isEmpty())
    }

    @Test fun plainHttpWorksOnThisPhoneWithTheWarningAndNowhereElse() {
        val stub = server(plain = true)
        test(stub.url)
        see(LiteModel.LOCAL_OPEN); see("PASS: Own server answered. Model: stub-1."); shot("4-http")
        tap("Save"); see("Saved.")
        assertTrue(turn().startsWith("The tool said"))
        test("http://llm.example.com:${stub.port}/v1"); see(LiteModel.HTTP_REFUSED)
        assertEquals("no warning about this phone there", 0, count(LiteModel.LOCAL_OPEN))
        test("http://localhost:${stub.port}/v1"); see(LiteModel.NOT_LOCALHOST)
    }

    /** X2: this phone's processor (x86_64) has no engine, so the page does not offer a phone model. */
    @Test fun withNoEngineThereIsNoPhoneModel() {
        assertTrue("the rig has no engine", !PhoneModel.available(app))
        assertEquals(0, count(LiteModel.Kind.PHONE.label))
    }

    @Test fun nobodyThereSaysSo() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        test("https://127.0.0.1:$port/v1"); see(LiteModel.NOBODY); shot("5-nobody")
        test("http://127.0.0.1:$port/v1"); see(LiteModel.NOBODY)
    }
}
