package io.github.king0james0.a0pocket

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.Base64
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * A throwaway model for the A0 Lite tests (house rule 29: no key or model of James's): HTTPS on 127.0.0.1 with a
 * certificate authority made for this run only ([caPem]). It speaks chat completions (below), and for L5 Claude's
 * Messages API and Gemini's API (one fixed text reply each), OpenAI's Responses API ([responses]) and each one's model
 * list; any key with [BAD_KEY] in it gets a 401.
 * - a user message with "slow": 40 pieces, 0.25 s apart (for Stop);
 * - with "fail": a 400 answer (an error the app must show as a sentence);
 * - any other user message: one terminal call, `ls` plus a check that the key is not in the shell;
 * - after a tool result: "The tool said: " and the start of what it printed.
 */
class StubModel(private val delayMs: Long = 0) {
    data class Seen(val auth: String?, val messages: Int, val last: String)

    val requests = CopyOnWriteArrayList<Seen>()
    /** Every request's path and headers, and every POST's path and body. */
    val heads = CopyOnWriteArrayList<Pair<String, Map<String, String>>>()
    val bodies = CopyOnWriteArrayList<Pair<String, JsonObject>>()
    val caPem: String
    val port: Int
    private val server: ServerSocket

    init {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(256) }
        val caKeys = keys.generateKeyPair()
        val leafKeys = keys.generateKeyPair()
        val ext = JcaX509ExtensionUtils()
        val from = Date(System.currentTimeMillis() - 60_000)
        val until = Date(System.currentTimeMillis() + 86_400_000)
        val caName = X500Name("CN=a0pocket throwaway test CA")
        val ca = JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(caName, BigInteger.ONE, from, until, caName, caKeys.public)
                .addExtension(Extension.basicConstraints, true, BasicConstraints(true))
                .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
                .addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(caKeys.public))
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(caKeys.private)))
        val leaf = JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(ca, BigInteger.TWO, from, until, X500Name("CN=127.0.0.1"), leafKeys.public)
                .addExtension(Extension.basicConstraints, true, BasicConstraints(false))
                .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature))
                .addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth))
                .addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.iPAddress, "127.0.0.1")))
                .addExtension(Extension.authorityKeyIdentifier, false, ext.createAuthorityKeyIdentifier(ca))
                .addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(leafKeys.public))
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(caKeys.private)))
        caPem = "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(ca.encoded) +
            "\n-----END CERTIFICATE-----\n"
        val password = "throwaway".toCharArray()
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setKeyEntry("leaf", leafKeys.private, password, arrayOf(leaf, ca)) }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val tls = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        server = tls.serverSocketFactory.createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        port = server.localPort
        thread(isDaemon = true, name = "stub-model") {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { s.use { answer(it.getInputStream(), it.getOutputStream()) } } }
            }
        }
    }

    val url get() = "https://127.0.0.1:$port/v1"

    fun close() = server.close()

    private fun answer(input: InputStream, out: OutputStream) {
        val head = generateSequence { readLine(input) }.takeWhile { it.isNotEmpty() }.toList()
        val headers = head.drop(1).associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { var n = 0; while (n < it.size) n += input.read(it, n, it.size - n) }
        val path = head.firstOrNull()?.split(" ")?.getOrNull(1).orEmpty()
        heads += path to headers
        if (listOf("authorization", "x-goog-api-key").any { BAD_KEY in headers[it].orEmpty() })
            return send(out, "401 Unauthorized", "application/json", """{"error":{"message":"the stub refused this key"}}""")
        if (head.firstOrNull()?.startsWith("GET") == true) return send(out, "200 OK", "application/json", when {
            "/v1beta/models" in path -> """{"models":[{"name":"models/stub-1","supportedGenerationMethods":["generateContent"]}]}"""
            "/models/" in path -> """{"id":"stub-1","max_tokens":1024}"""            // Claude: one model, for its max_tokens
            else -> """{"data":[{"id":"stub-1"}]}"""
        })
        val asked = Json.parseToJsonElement(String(body)).jsonObject
        bodies += path to asked
        when {
            path.endsWith("/messages") -> return stream(out, CLAUDE)
            ":streamGenerateContent" in path -> return stream(out, GEMINI)
            path.endsWith("/responses") -> return responses(asked, headers, out)
        }
        val messages = asked["messages"]!!.jsonArray
        val last = messages.last().jsonObject
        val role = (last["role"] as JsonPrimitive).content
        val text = (last["content"] as? JsonPrimitive)?.contentOrNull ?: last["content"].toString()
        requests += Seen(headers["authorization"], messages.size, role)
        Thread.sleep(delayMs)
        if (role == "user" && "fail" in text) return send(out, "400 Bad Request", "application/json", """{"error":{"message":"the stub refused this"}}""")
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".toByteArray())
        fun event(e: JsonObject) { out.write("data: $e\n\n".toByteArray()); out.flush() }
        fun piece(s: String) = event(buildJsonObject { putJsonArray("choices") { addJsonObject { putJsonObject("delta") { put("content", s) } } } })
        when {
            role == "user" && "slow" in text -> for (i in 0 until 40) { piece("slow$i "); Thread.sleep(250) }
            role == "user" -> event(buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("delta") { putJsonArray("tool_calls") { addJsonObject {
                    put("index", 0); put("id", "call_${requests.size}"); put("type", "function")
                    putJsonObject("function") { put("name", "terminal"); put("arguments", buildJsonObject { put("command", COMMAND) }.toString()) }
                } } } } }
            })
            else -> listOf("The tool ", "said: ", text.take(200).replace("\n", " | ")).forEach(::piece)
        }
        val user = messages.last { (it.jsonObject["role"] as JsonPrimitive).content == "user" }.jsonObject["content"].toString()
        if ("nousage" !in user)                        // L9: a provider that sends no token numbers
            event(buildJsonObject { putJsonArray("choices") {}; putJsonObject("usage") { put("prompt_tokens", 111); put("completion_tokens", 22); put("total_tokens", 133) } })
        out.write("data: [DONE]\n\n".toByteArray())
        out.flush()
    }

    /** OpenAI's Responses API: a terminal call first ([RESPONSES_COMMAND], its arguments in two pieces), then what it printed. */
    private fun responses(asked: JsonObject, headers: Map<String, String>, out: OutputStream) {
        val input = asked["input"]!!.jsonArray
        val last = input.last().jsonObject
        fun s(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        requests += Seen(headers["authorization"], input.size, s(last, "type") ?: s(last, "role").orEmpty())
        val events = mutableListOf<JsonObject>()
        if (s(last, "type") == "function_call_output") {
            listOf("The tool ", "said: ", s(last, "output").orEmpty().take(200).replace("\n", " | ")).forEach { piece ->
                events += buildJsonObject { put("type", "response.output_text.delta"); put("item_id", "msg_1"); put("delta", piece) }
            }
        } else {
            val arguments = buildJsonObject { put("command", RESPONSES_COMMAND) }.toString()
            fun item(done: Boolean) = buildJsonObject {
                put("type", "function_call"); put("id", "fc_1"); put("call_id", "call_r1"); put("name", "terminal"); put("arguments", if (done) arguments else "")
            }
            events += buildJsonObject { put("type", "response.output_item.added"); put("output_index", 0); put("item", item(false)) }
            arguments.chunked(arguments.length / 2 + 1).forEach { piece ->
                events += buildJsonObject { put("type", "response.function_call_arguments.delta"); put("item_id", "fc_1"); put("delta", piece) }
            }
            events += buildJsonObject { put("type", "response.output_item.done"); put("output_index", 0); put("item", item(true)) }
        }
        events += buildJsonObject {
            put("type", "response.completed")
            putJsonObject("response") { putJsonObject("usage") { put("input_tokens", 100); put("output_tokens", 20); put("total_tokens", 120) } }
        }
        stream(out, events.map { it.toString() })
    }

    private fun stream(out: OutputStream, events: List<String>) {
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".toByteArray())
        for (e in events) { out.write("data: $e\n\n".toByteArray()); out.flush() }
    }

    private fun send(out: OutputStream, status: String, type: String, body: String) {
        out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (line.isEmpty()) null else line.toString()
            if (b == '\n'.code) return line.toString().removeSuffix("\r")
            line.append(b.toChar())
        }
    }

    /** An HTTPS client that trusts this run's certificate authority, for the app's own "Test" call. */
    fun client(): OkHttpClient {
        val ca = CertificateFactory.getInstance("X.509").generateCertificate(caPem.byteInputStream())
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("ca", ca) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }.trustManagers[0] as X509TrustManager
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        return OkHttpClient.Builder().sslSocketFactory(tls.socketFactory, trust).build()
    }

    companion object {
        const val COMMAND = "ls; echo key-lines=$(env | grep -c STUB_API_KEY); seq 1 12"    // seq: output long enough to fold
        /** L5's planted key: it must reach the stub, and no command, file or log. */
        const val PLANTED = "sk-a0p10-planted-7f3a9c51"
        /** A key the stub answers with 401. */
        const val BAD_KEY = "bad-key"
        // greps the key's tail only, so this command (kept in the chat's file) never holds the whole planted key
        const val RESPONSES_COMMAND = "echo env-hits=$(env | grep -c 7f3a9c51); " +
            "echo proc-hits=$(tr '\\0' '\\n' < /proc/\$PPID/environ | grep -c 7f3a9c51); echo var-hits=$(env | grep -c _API_KEY)"
        private val CLAUDE = listOf(
            """{"type":"message_start","message":{"usage":{"input_tokens":100,"output_tokens":1}}}""",
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Claude stub "}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"answered."}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":20}}""",
            """{"type":"message_stop"}""",
        )
        private val GEMINI = listOf(
            """{"candidates":[{"content":{"role":"model","parts":[{"text":"Gemini stub answered."}]}}],"usageMetadata":{"promptTokenCount":100,"totalTokenCount":120}}""",
        )
    }
}
