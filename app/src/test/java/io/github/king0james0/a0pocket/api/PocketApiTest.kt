package io.github.king0james0.a0pocket.api

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PocketApiTest {
    private val key = "ph-947d1cb1df1e923c.secret"

    private fun api(fake: FakePlugin, k: String? = key) = PocketApi("https://a0.example.com:8443", { k }, fake.client)

    @Test
    fun anUploadStreamsTheFileWithItsLengthAndOpensItOnlyToSend() = runBlocking {
        val size = 3 * 1024 * 1024 + 7
        val data = ByteArray(size) { (it % 251).toByte() }
        val fake = FakePlugin(mapOf("attachment_upload?context_id=jxClhDed&filename=clip.mp4" to
            (200 to Contract.example("`POST attachment_upload`"))))
        var opened = 0
        val up = api(fake).attachmentUpload("jxClhDed", "clip.mp4", size.toLong()) { opened++; data.inputStream() }
        assertEquals("3fa9c1d2e4b5_photo.jpg", up.name)
        val body = fake.seen.single().body!!
        assertEquals(0, opened)                                   // the fake never sent it: nothing was read
        assertEquals(size.toLong(), body.contentLength())         // a Content-Length, never chunked (411)
        assertTrue(body.isOneShot())                              // OkHttp never repeats it: a repeat is one more copy
        val sent = okio.Buffer().also { body.writeTo(it) }.readByteArray()
        assertEquals(1, opened)
        assertTrue(sent.contentEquals(data))
        assertEquals(500L * 1024 * 1024, PocketApi.MAX_UPLOAD)    // the plugin's limit (CONTRACT.md)
        assertTrue(Contract.text.contains("at most 500 MB"))
    }

    @Test
    fun healthDecodesTheContractExampleAndSendsNoKey() = runBlocking {
        val fake = FakePlugin(mapOf("health" to (200 to Contract.example("`GET health`"))))
        val h = api(fake).health()
        assertEquals("1.0", h.contract)
        val req = fake.seen.single()
        assertEquals("GET", req.method)
        assertEquals("https://a0.example.com:8443/api/plugins/a0_pocket/v1/health", req.url.toString())
        assertEquals("1.0", req.header("X-A0Pocket-Contract"))
        assertNull(req.header("X-A0Pocket-Key"))
    }

    @Test
    fun pairSessionAndUnpairDecodeTheirContractExamples() = runBlocking {
        val fake = FakePlugin(mapOf(
            "pair" to (200 to Contract.example("`POST pair`")),
            "session" to (200 to Contract.example("`GET session`")),
            "unpair" to (200 to Contract.example("`POST unpair`")),
        ))
        val a = api(fake)
        assertEquals("ph-947d1cb1df1e923c", a.pair("ABCD-EFGH", "Pixel 8", "0.1.0").deviceId)
        assertEquals("v2.16", a.session().agentZero)
        assertEquals("ph-947d1cb1df1e923c", a.unpair().deviceId)
        assertNull(fake.seen[0].header("X-A0Pocket-Key"))                    // pair: no key
        assertEquals(key, fake.seen[1].header("X-A0Pocket-Key"))             // session: keyed
        assertEquals("POST", fake.seen[2].method)
    }

    @Test
    fun anErrorAnswerBecomesItsCodeAndSentence() = runBlocking {
        val body = """{"ok": false, "error": {"code": "too_many_attempts", "message": "Wait.", "retry_after": 7}}"""
        val fake = FakePlugin(mapOf("session" to (429 to body)))
        try {
            api(fake).session()
            fail("a 429 must throw")
        } catch (e: PocketApiException) {
            assertEquals(429, e.status)
            assertEquals("too_many_attempts", e.code)
            assertEquals(7, e.retryAfterS)
        }
    }

    @Test
    fun aNonJsonAnswerOfAgentZeroItselfIsItsStatus() = runBlocking {   // CONTRACT "Answers": 404/405 text/plain
        val fake = FakePlugin(emptyMap())
        try {
            api(fake).inboxUnreadCount()
            fail("a 404 must throw")
        } catch (e: PocketApiException) {
            assertEquals("http_404", e.code)
        }
    }

    @Test
    fun aKeyedCallBeforePairingNeverReachesTheServer() = runBlocking {
        val fake = FakePlugin(mapOf("session" to (200 to Contract.example("`GET session`"))))
        try {
            api(fake, k = null).session()
            fail("no key must throw")
        } catch (e: PocketApiException) {
            assertEquals("not_paired", e.code)
        }
        assertTrue(fake.seen.isEmpty())
    }

    @Test
    fun inboxCallsSendTheContractBodies() = runBlocking {
        val row = """{"id": 17, "kind": "reply", "context_id": "Ab3dE5gH", "task_uuid": null, "title": "t",
            "preview": "p", "created_at": 1764790000.5, "read": false}"""
        val fake = FakePlugin(mapOf(
            "inbox_list?limit=50" to (200 to """{"ok": true, "items": [$row], "unread": 3}"""),
            "inbox_mark_read" to (200 to """{"ok": true, "changed": 1}"""),
            "inbox_delete" to (200 to """{"ok": true, "deleted": 2}"""),
        ))
        val a = api(fake)
        assertEquals(17L, a.inboxList().items.single().id)
        assertEquals(1, a.inboxMarkRead(ids = listOf(17)).changed)
        assertEquals(2, a.inboxDelete(all = true).deleted)
        val bodies = fake.seen.drop(1).map { r -> okio.Buffer().also { r.body!!.writeTo(it) }.readUtf8() }
        assertEquals("""{"ids":[17]}""", bodies[0])
        assertEquals("""{"all":true}""", bodies[1])
    }

    /** CONTROL: the decode is strict, so a contract that drops a field the client needs turns this red. */
    @Test
    fun aContractExampleMissingAFieldTheClientNeedsFails() = runBlocking {
        val broken = Contract.example("`GET session`").replace("\"agent_zero\"", "\"agent_zero_renamed\"")
        val fake = FakePlugin(mapOf("session" to (200 to broken)))
        try {
            api(fake).session()
            fail("a missing field must fail the decode")
        } catch (e: SerializationException) {
            assertTrue(e.message.orEmpty().contains("agent_zero"))
        }
    }

    /** A lost network is a PocketApiException, so the chat screens' one catch shows it instead of crashing. */
    @Test
    fun aLostNetworkIsAPocketApiException() = runBlocking {
        val down = okhttp3.OkHttpClient.Builder().addInterceptor { throw java.io.IOException("unreachable") }.build()
        try {
            PocketApi("https://a0.example.com:8443", { key }, down).chatsList()
            fail("a lost network must throw")
        } catch (e: PocketApiException) {
            assertEquals("no_connection", e.code)
        }
    }

    /** An untrusted certificate keeps its own sentence (the run sheet's CA step relies on it). The test above is its control. */
    @Test
    fun anUntrustedCertificateIsNotCalledALostNetwork() = runBlocking {
        val noAnchor = javax.net.ssl.SSLHandshakeException("no trust anchor")
            .apply { initCause(java.security.cert.CertificateException(java.security.cert.CertPathValidatorException("Trust anchor for certification path not found."))) }
        val untrusted = okhttp3.OkHttpClient.Builder().addInterceptor { throw noAnchor }.build()
        try {
            PocketApi("https://a0.example.com:8443", { key }, untrusted).chatsList()
            fail("an untrusted certificate must throw")
        } catch (e: PocketApiException) {
            assertEquals("tls_untrusted", e.code)
            assertEquals("This phone does not trust the server's HTTPS certificate.", e.message)
        }
    }

    /** A TLS line cut mid-way, or a handshake cut with no certificate cause, is a lost network, not a trust problem. */
    @Test
    fun aCutTlsLineIsALostNetwork() = runBlocking {
        for (cut in listOf(javax.net.ssl.SSLException("Read error"), javax.net.ssl.SSLHandshakeException("Connection reset"))) {
            val down = okhttp3.OkHttpClient.Builder().addInterceptor { throw cut }.build()
            try {
                PocketApi("https://a0.example.com:8443", { key }, down).chatsList()
                fail("a cut line must throw")
            } catch (e: PocketApiException) {
                assertEquals(cut.message, "no_connection", e.code)
            }
        }
    }
}
