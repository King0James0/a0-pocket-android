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
import java.security.KeyStore
import java.util.Base64
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/**
 * A throwaway chat-completions model for the A0 Lite tests (house rule 29: no key or model of James's): HTTPS on
 * 127.0.0.1 with a certificate authority made for this run only ([caPem]), streamed replies as OpenAI sends them.
 * - a user message with "slow": 40 pieces, 0.25 s apart (for Stop);
 * - with "fail": a 400 answer (an error the app must show as a sentence);
 * - any other user message: one terminal call, `ls` plus a check that the key is not in the shell;
 * - after a tool result: "The tool said: " and the start of what it printed.
 */
class StubModel(private val delayMs: Long = 0) {
    data class Seen(val auth: String?, val messages: Int, val last: String)

    val requests = CopyOnWriteArrayList<Seen>()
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
        if (head.firstOrNull()?.startsWith("GET") == true) {
            return send(out, "200 OK", "application/json", """{"data":[{"id":"stub-1"}]}""")
        }
        val messages = Json.parseToJsonElement(String(body)).jsonObject["messages"]!!.jsonArray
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
        val asked = messages.last { (it.jsonObject["role"] as JsonPrimitive).content == "user" }.jsonObject["content"].toString()
        if ("nousage" !in asked)                          // L9: a provider that sends no token numbers
            event(buildJsonObject { putJsonArray("choices") {}; putJsonObject("usage") { put("prompt_tokens", 111); put("completion_tokens", 22); put("total_tokens", 133) } })
        out.write("data: [DONE]\n\n".toByteArray())
        out.flush()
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

    companion object {
        const val COMMAND = "ls; echo key-lines=$(env | grep -c STUB_API_KEY); seq 1 12"    // seq: output long enough to fold
    }
}
