package io.github.king0james0.a0pocket.pairing

import io.github.king0james0.a0pocket.api.Contract
import io.github.king0james0.a0pocket.api.FakePlugin
import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.PocketApiException
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A3 against CONTRACT.md "Pairing" and "POST pair". */
class PairingTest {
    /** The contract's QR example, as it is (Stage 5 gave it a real address with a numeric port). */
    private val qrExample = Contract.text.lines()
        .dropWhile { !it.startsWith("## Pairing") }.dropWhile { it.trim() != "```json" }.drop(1).first()

    @Test
    fun theContractsQrReads() {
        val t = Pairing.qr(qrExample).getOrThrow()
        assertEquals(Pairing.Target("https://agent-zero.example:8443", "ABCD-EFGH"), t)
    }

    @Test
    fun anotherQrFormatOrHttpIsRefused() {                              // CONTROL: the reader is not "accept all"
        assertTrue(Pairing.qr(qrExample.replace("\"a0pocket\": 1", "\"a0pocket\": 2")).isFailure)
        assertTrue(Pairing.qr(qrExample.replace("https://", "http://")).isFailure)
        assertTrue(Pairing.qr("not json").isFailure)
        assertTrue(Pairing.url("http://server:8080").isFailure)
    }

    @Test
    fun aTypedCodeFollowsTheServersRule() {                             // CONTRACT: lower case, O = 0, I and L = 1
        assertEquals("AB10-1100", Pairing.code("ab1o il00").getOrThrow())
        assertTrue(Pairing.code("ABC").isFailure)
        assertEquals("https://server.example:8443", Pairing.url(" server.example:8443/ ").getOrThrow())
    }

    @Test
    fun aGoodCodeIsKeptAsTheKeyHeader() = runBlocking {
        val plugin = FakePlugin(mapOf("pair" to (200 to Contract.example("`POST pair`"))))
        var kept: Pair<String, String>? = null
        val p = Pairing.pair(Pairing.Target("https://server.example", "ABCD-EFGH"), plugin.client, "Pixel 8", "0.1.0") { u, k -> kept = u to k }
        assertEquals("https://server.example" to "${p.deviceId}.${p.key}", kept)
        val req = plugin.seen.single()
        assertEquals(PocketApi.PREFIX + "pair", req.url.encodedPath)
        assertEquals(null, req.header("X-A0Pocket-Key"))                 // pair is not keyed
        val body = Buffer().also { req.body!!.writeTo(it) }.readUtf8()
        assertTrue("\"code\":\"ABCD-EFGH\"" in body && "\"device_name\":\"Pixel 8\"" in body)
    }

    @Test
    fun aUsedCodeKeepsNothingAndShowsTheServersSentence() = runBlocking {
        val sentence = "This code is wrong, used, or older than 10 minutes."
        val plugin = FakePlugin(mapOf("pair" to (401 to """{"ok":false,"error":{"code":"code_invalid","message":"$sentence"}}""")))
        var kept = false
        val e = runCatching { Pairing.pair(Pairing.Target("https://server.example", "ABCD-EFGH"), plugin.client, "x", "0.1.0") { _, _ -> kept = true } }
            .exceptionOrNull()
        assertTrue(e is PocketApiException && !kept)
        assertEquals(sentence, Pairing.problem(e!!))
        assertTrue(Pairing.problem(PocketApiException(404, "http_404", "x")).contains("no A0 Pocket plugin"))
        assertTrue(Pairing.problem(PocketApiException(0, "no_connection", "x")).contains("Check the address"))
    }
}
