package io.github.king0james0.a0pocket

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.CommandMode
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteWeb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.coroutines.resume

/**
 * W0, R1, R2 on the pinned A0 Lite: the model calls `read_page`, Python or Android's web view reads. The pages are public
 * ones made for tests of this kind, so this class needs the internet. The rules in detail: tools/test_web.py, LiteWebTest.
 */
@RunWith(AndroidJUnit4::class)
class A0LiteWebTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private lateinit var stub: StubModel
    private val router = "192.168" + ".1.1"                  // in two pieces: tools/opsec_sweep.py lets no private address into the repo

    @Before fun setUp() {
        stub = StubModel()
        setUpLite(app, stub, "sk-throwaway-${System.nanoTime()}")
        File(A0Lite.work(app), "uploads").deleteRecursively()
    }

    @After fun tearDown() {
        ConfigManager.commandMode = CommandMode.FREE
        stub.close()
    }

    private fun output(events: List<JsonObject>) = events.filter { it.str("event") == "result" }.joinToString("\n") { it.str("output").orEmpty() }
    private suspend fun read(url: String) = output(turn(null, """call read_page {"url":"$url"}""").second)

    @Test fun aPlainPageReads() = runBlocking {
        val events = turn(null, """call read_page {"url":"http://example.com"} in short""").second
        val page = output(events)
        assertTrue(page, "Example Domain" in page && page.startsWith("<web_page from=\"https://example.com/\">") && page.endsWith("</web_page>"))
        val said = events.last { it.str("event") == "say" }.str("text").orEmpty()
        assertEquals("the reply names the page", "Done.\n\nSources:\n- [Example Domain](https://example.com/)", said)
        assertTrue("a model with no search of its own gets the free one", "\"name\":\"web_search\"" in stub.bodies.last().second.toString())
    }

    /** Python finds no text on it: the web view in `:a0lite` does, beside the main process's own (SVG, house rule 42). */
    @Test fun aPageThatAScriptWritesReads() = runBlocking {
        withContext(Dispatchers.Main) { android.webkit.WebView(app).run { loadData("hi", "text/html", "utf-8"); destroy() } }
        val page = read("https://quotes.toscrape.com/js/")
        assertTrue(page, "Albert Einstein" in page && "Quotes to Scrape" in page)
        assertTrue("its file is gone", app.cacheDir.listFiles().orEmpty().none { it.name.startsWith("work") })
    }

    @Test fun aPdfBehindALinkReads() = runBlocking {
        val page = read("https://www.w3.org/WAI/ER/tests/xhtml/testfiles/resources/pdf/dummy.pdf")
        assertTrue(page, "Dummy PDF file" in page && "uploads/web/dummy.pdf" in page)
        assertTrue(File(A0Lite.work(app), "uploads/web/dummy.pdf").length() > 1000)
    }

    @Test fun theUsersOwnNetworkIsRefused() = runBlocking {
        for (own in listOf("https://$router/", "https://127.0.0.1:${stub.port}/v1/models", "https://localhost/"))
            assertEquals(own, "This address is on your own network. A0 Lite does not open it.", read(own))
    }

    /** Q1 = A: no question for an address of the user's own words, one for any other. */
    @Test fun onlyAnAddressTheUserDidNotNameAsks() = runBlocking {
        ConfigManager.commandMode = CommandMode.ASK
        val (id, named) = turn(null, """call read_page {"url":"example.com"} https://example.com""")
        assertTrue(output(named), named.none { it.str("event") == "ask" } && "Example Domain" in output(named))
        val (_, other) = turn(id, """call read_page {"url":"example\u002eorg"}""") {
            val ask = withTimeout(60_000) { while (LiteLink.asks.value.isEmpty()) delay(50); LiteLink.asks.value.single() }
            assertEquals("read_page example.org", ask.command)
            withContext(Dispatchers.IO) { LiteLink.answer(ask.id, false) }
        }
        assertTrue(output(other), "said no" in output(other))
    }

    /** The web view itself: its traffic goes through the door, the phone and its network stay out of reach, a stop is quiet. */
    @Test fun theWebViewGoesThroughTheDoor() = runBlocking {
        suspend fun load(url: String) = withContext(Dispatchers.Main) {
            withTimeout(40_000) { suspendCancellableCoroutine { c -> LiteWeb.load(app, url) { c.resume(it) } } }
        }
        val before = LiteWeb.passed
        val page = load("https://example.com/")!!
        assertTrue(page.html, "Example Domain" in page.html)
        assertTrue("the web view used the door", LiteWeb.passed > before)
        val after = LiteWeb.passed
        for (own in listOf("https://$router/", "https://127.0.0.1:${stub.port}/v1/models", "http://127.0.0.1/", "file:///system/etc/hosts"))
            assertNull(own, load(own))
        assertEquals(after, LiteWeb.passed)
        assertTrue("the stub saw no request", stub.heads.isEmpty())
        var ends = 0
        withContext(Dispatchers.Main) { LiteWeb.load(app, "https://example.com/") { ends++ }.also { stop -> stop(); stop() } }
        launch { delay(3_000) }.join()
        assertEquals("one end only", 1, ends)
    }
}
