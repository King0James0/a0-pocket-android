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
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.Base64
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
 * - a user message with "slow": 40 pieces, 0.25 s apart (for Stop); with "slow long" 160;
 * - with "fail": a 400 answer (an error the app must show as a sentence);
 * - with "python": one terminal call that runs `python3` and fetches this stub's model list ([python]);
 * - with "draw a cat": one terminal call that draws `cat.png`, writes `notes.txt`, shows itself the picture with A0
 *   Lite's `image` and makes a link that leads out of the work folder ([CAT]); then a reply that names all of them
 *   ([CAT_REPLY]); a picture of the user's: "I see a picture.";
 * - `call <tool> {arguments}`: that tool with those arguments, one call for each such line; with "in short" the reply after
 *   it is only "Done."; with "heavy" the reply counts 5,000 tokens and not 133;
 * - with "<part>" (a helper that reads a document): "code is <number>" when the part has one, else "NOTHING";
 * - any other user message: one terminal call, `ls` plus a check that the key is not in the shell;
 * - after a tool result: "The tool said: " and the start of what it printed.
 */
class StubModel(private val delayMs: Long = 0, own: ThrowawayCa.Issued? = null, private val plain: Boolean = false, at: Int = 0) {
    data class Seen(val auth: String?, val messages: Int, val last: String)

    val requests = CopyOnWriteArrayList<Seen>()
    /** Every request's path and headers, and every POST's path and body. */
    val heads = CopyOnWriteArrayList<Pair<String, Map<String, String>>>()
    val bodies = CopyOnWriteArrayList<Pair<String, JsonObject>>()
    /** S1-S3: the `error` a request with a search tool is refused with; null = "btc price" is answered with a search. */
    @Volatile var noSearch: String? = null
    /** Status line and body for every request to the model. */
    @Volatile var fault: Pair<String, String>? = null
    /** M5: the body of every request to have a sound written out. */
    val sounds = CopyOnWriteArrayList<ByteArray>()
    /** M3: a model that refuses every request that holds a picture. */
    @Volatile var blind = false
    /** What the phone model holds, in tokens of 2 characters; a longer request is refused in llama.cpp's words. 0 = everything. */
    @Volatile var window = 0
    val caPem: String
    val port: Int
    private val server: ServerSocket

    init {
        val ca = ThrowawayCa()
        val leaf = own ?: ca.issue()                             // X1: [own] = a model app's self-signed one, [plain] = http
        caPem = ca.pem
        val password = "throwaway".toCharArray()
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null); setKeyEntry("leaf", leaf.keys.private, password, if (own != null) arrayOf(own.certificate) else arrayOf(leaf.certificate, ca.certificate))
        }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val tls = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        server = (if (plain) javax.net.ServerSocketFactory.getDefault() else tls.serverSocketFactory).createServerSocket(at, 50, InetAddress.getByName("127.0.0.1"))
        port = server.localPort
        thread(isDaemon = true, name = "stub-model") {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { s.use { answer(it.getInputStream(), it.getOutputStream()) } } }
            }
        }
    }

    val url get() = "http${if (plain) "" else "s"}://127.0.0.1:$port/v1"

    fun close() = server.close()

    private fun answer(input: InputStream, out: OutputStream) {
        val head = generateSequence { readLine(input) }.takeWhile { it.isNotEmpty() }.toList()
        val headers = head.drop(1).associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { var n = 0; while (n < it.size) n += input.read(it, n, it.size - n) }
        val path = head.firstOrNull()?.split(" ")?.getOrNull(1).orEmpty()
        heads += path to headers
        if (path.endsWith("/audio/transcriptions")) {                    // M5: OpenAI's speech to text
            sounds += body
            return send(out, "200 OK", "application/json", """{"text":"buy milk and eggs"}""")
        }
        auth.answer(path, String(body), headers["authorization"])?.let { (status, json) -> return send(out, status, "application/json", json) }
        if (listOf("authorization", "x-goog-api-key").any { BAD_KEY in headers[it].orEmpty() })
            return send(out, "401 Unauthorized", "application/json", """{"error":{"message":"the stub refused this key"}}""")
        if (path == "/file") {                                              // X2: a file server
            out.write("HTTP/1.1 200 OK\r\nContent-Length: ${FILE.size}\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(FILE); return out.flush()
        }
        if (head.firstOrNull()?.startsWith("GET") == true) return send(out, "200 OK", "application/json", when {
            "/v1beta/models" in path -> """{"models":[{"name":"models/stub-1","supportedGenerationMethods":["generateContent"]}]}"""
            "/models/" in path -> """{"id":"stub-1","max_tokens":1024}"""            // Claude: one model, for its max_tokens
            else -> """{"data":[{"id":"stub-1"}]}"""
        })
        val asked = Json.parseToJsonElement(String(body)).jsonObject
        bodies += path to asked
        fault?.let { (status, json) -> return send(out, status, "application/json", json) }
        noSearch?.let { said -> if (Regex("\"type\": ?\"web_search|googleSearch").containsMatchIn(String(body))) return send(out, "400 Bad Request", "application/json", """{"error":$said}""") }
        if ("/images/" in path || path.endsWith(":generateContent")) return paint(path, String(body), input, out)
        if ("btc price" in String(body)) when {                              // S1-S3
            path.endsWith("/responses") -> return stream(out, SEARCH_OPENAI)
            ":streamGenerateContent" in path -> return stream(out, if (noSearch == null) SEARCH_GEMINI else GEMINI)
            path.endsWith("/messages") -> return stream(out, when {
                noSearch != null || "\"tool_result\"" in String(body) -> CLAUDE
                "mixed" in String(body) -> SEARCH_MIXED
                else -> SEARCH_CLAUDE
            })
        }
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
        if (window > 0 && body.size / 2 > window) return send(out, "400 Bad Request", "application/json", """{"error":{"code":400,"message":"request (${body.size / 2} tokens) exceeds the available context size ($window tokens), try increasing it","type":"exceed_context_size_error","n_prompt_tokens":${body.size / 2},"n_ctx":$window}}""")
        if (blind && "image_url" in String(body)) return send(out, "400 Bad Request", "application/json", """{"error":{"message":"the stub takes no pictures"}}""")
        val own = role == "user" && !text.startsWith("call helper")             // E1: the words in a helper's job are for the helper
        if (own && "fail" in text) return send(out, "400 Bad Request", "application/json", """{"error":{"message":"the stub refused this"}}""")
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".toByteArray())
        fun event(e: JsonObject) { out.write("data: $e\n\n".toByteArray()); out.flush() }
        fun piece(s: String) = event(buildJsonObject { putJsonArray("choices") { addJsonObject { putJsonObject("delta") { put("content", s) } } } })
        when {
            role == "user" && "<part>" in text -> piece(Regex("code is \\d+").find(text)?.value ?: "NOTHING")      // E1: a helper that reads
            own && "slow" in text -> for (i in 0 until if ("slow long" in text) 160 else 40) { piece("slow$i "); Thread.sleep(250) }
            role == "user" && "image_url" in text ->
                piece(if (messages.getOrNull(messages.size - 2)?.jsonObject?.get("role") == JsonPrimitive("tool")) CAT_REPLY else "I see a picture.")
            role == "user" && ("[An image was here" in text || "Files: uploads/" in text) -> piece("I see no picture.")
            role == "user" -> event(buildJsonObject {
                val command = if ("python" in text) python() else if ("draw a cat" in text) CAT else COMMAND
                val calls = Regex("^call (\\w+) (\\{.*\\})", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
                    .ifEmpty { listOf("terminal" to buildJsonObject { put("command", command) }.toString()) }
                putJsonArray("choices") { addJsonObject { putJsonObject("delta") { putJsonArray("tool_calls") { calls.forEachIndexed { i, (name, arguments) -> addJsonObject {
                    put("index", i); put("id", "call_${requests.size}_$i"); put("type", "function")
                    putJsonObject("function") { put("name", name); put("arguments", arguments) }
                } } } } } }
            })
            role == "tool" && "in short" in messages.last { it.jsonObject["role"] == JsonPrimitive("user") }.toString() -> piece("Done.")
            else -> listOf("The tool ","said: ", text.take(200).replace("\n", " | ")).forEach(::piece)
        }
        val user = messages.last { (it.jsonObject["role"] as JsonPrimitive).content == "user" }.jsonObject["content"].toString()
        if ("nousage" !in user)                        // L9: a provider that sends no token numbers
            event(buildJsonObject { putJsonArray("choices") {}; putJsonObject("usage") { put("prompt_tokens", 111); put("completion_tokens", 22); put("total_tokens", if ("heavy" in user) 5000 else 133) } })
        if ("heavy" in user) Thread.sleep(700)          // E1: another answer's numbers can come before this one is over
        out.write("data: [DONE]\n\n".toByteArray())
        out.flush()
    }

    /** G2: the line of a picture request was cut by the app before an answer ("takes long" is never answered). */
    @Volatile var cut = false

    /**
     * G2: OpenAI's Image API and Gemini's `generateContent` as their pages gave them on 2026-12-23: one picture in base64;
     * "forbidden" is refused, by OpenAI with an error, by Google with a reply that has no picture.
     */
    private fun paint(path: String, body: String, input: InputStream, out: OutputStream) {
        val google = path.endsWith(":generateContent")
        if ("takes long" in body) { runCatching { input.read() }; cut = true; return }
        if ("forbidden" in body) return if (google) send(out, "200 OK", "application/json", """{"candidates":[{"finishReason":"IMAGE_SAFETY","finishMessage":"the stub blocks this picture"}]}""")
            else send(out, "400 Bad Request", "application/json", """{"error":{"message":"the stub blocks this picture","code":"moderation_blocked"}}""")
        val png = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(64, 48, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(-65536) }
            .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().let { Base64.getEncoder().encodeToString(it) }
        send(out, "200 OK", "application/json", if (google) """{"candidates":[{"content":{"role":"model","parts":[{"text":"Here it is."},{"inlineData":{"mimeType":"image/png","data":"$png"}}]},"finishReason":"STOP"}]}"""
            else """{"created":0,"data":[{"b64_json":"$png"}],"output_format":"png"}""")
    }

    val base get() = "https://127.0.0.1:$port"
    val auth = Auth()

    /** R5: `python3` in A0 Lite's shell, fetching this stub's model list over https ("stub-1" comes back). */
    fun python() = "command -v python3; python3 -c \"import sys, urllib.request as u; " +
        "print('py-ok', sys.version.split()[0]); print(u.urlopen('$url/models').read().decode())\""

    /**
     * L6: OpenAI's sign-in on the open-source track as its pages document it (discovery, RS256 keys, the code and
     * refresh grants with a rotating refresh token, revoke), the ChatGPT model list, and Responses that take tools only
     * in a namespace. [authorize] stands in for the browser and OpenAI's sign-in page.
     */
    inner class Auth {
        private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val clientId = "oaiapp_stub"
        @Volatile var expiresIn = 3600
        @Volatile var scope = "chatgpt.tokens.use.direct email offline_access openid profile resource.invoke"
        @Volatile var badSignature = false
        @Volatile var planError: Pair<String, String>? = null                // status line and body for ChatGPT /responses
        @Volatile var refuseRefresh: String? = null                        // status line for every refresh
        val asked = CopyOnWriteArrayList<Map<String, String>>()            // every authorize request's parameters
        val access = CopyOnWriteArrayList<String>()                        // every access token issued, in order
        val bearers = CopyOnWriteArrayList<String>()                       // the token on every ChatGPT /responses request
        val revoked = CopyOnWriteArrayList<String>()
        val staleRefreshes = CopyOnWriteArrayList<String>()                // a refresh token used after it rotated
        @Volatile private var refresh = ""
        private var n = 0

        fun authorize(url: String): Map<String, String> = form(url.substringAfter("?")).also { asked += it }

        /** The browser coming back to the app's loopback listener with [query] (a raw socket: the app allows no cleartext client). */
        fun callback(asked: Map<String, String>, query: String) {
            val u = java.net.URI(asked.getValue("redirect_uri"))
            java.net.Socket("127.0.0.1", u.port).use { s ->
                s.getOutputStream().write("GET ${u.path}?$query HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n".toByteArray())
                s.getInputStream().readBytes()
            }
        }

        /** The user signs in and allows plan use: OpenAI's page, then the redirect with the code and the issued client id. */
        fun signIn(url: String) = authorize(url).let { callback(it, "code=code-stub&state=${it["state"]}&client_id=$clientId&scope=" + scope.replace(" ", "+")) }

        @Synchronized
        private fun tokens(nonce: String?): String {
            n++
            val token = "chatgpt-access-$n"; refresh = "chatgpt-refresh-$n"; access += token
            return buildJsonObject {
                put("access_token", token); put("refresh_token", refresh); put("token_type", "Bearer"); put("expires_in", expiresIn); put("scope", scope)
                if (nonce != null) put("id_token", idToken(nonce))
            }.toString()
        }

        private fun idToken(nonce: String): String {
            fun b64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
            val head = b64("""{"alg":"RS256","kid":"stub-key","typ":"JWT"}""".toByteArray())
            val now = System.currentTimeMillis() / 1000
            val body = b64(buildJsonObject {
                put("iss", base); put("aud", clientId); put("sub", "user-stub"); put("email", "stub@example.com")
                put("nonce", nonce); put("iat", now); put("exp", now + 3600)
            }.toString().toByteArray())
            val sig = java.security.Signature.getInstance("SHA256withRSA").run { initSign(keys.private); update("$head.$body".toByteArray()); sign() }
            if (badSignature) sig[0] = (sig[0] + 1).toByte()
            return "$head.$body.${b64(sig)}"
        }

        fun answer(path: String, body: String, bearer: String?): Pair<String, String>? {
            val f = form(body)
            fun b64(b: java.math.BigInteger) = Base64.getUrlEncoder().withoutPadding().encodeToString(b.toByteArray().dropWhile { it == 0.toByte() }.toByteArray())
            val key = keys.public as java.security.interfaces.RSAPublicKey
            return when {
                path == "/.well-known/openid-configuration" -> "200 OK" to
                    """{"issuer":"$base","jwks_uri":"$base/jwks","revocation_endpoint":"$base/oauth/revoke"}"""
                path == "/jwks" -> "200 OK" to """{"keys":[{"kty":"RSA","kid":"stub-key","alg":"RS256","n":"${b64(key.modulus)}","e":"${b64(key.publicExponent)}"}]}"""
                path == "/api/accounts/oauth/token" && f["grant_type"] == "authorization_code" -> {
                    val a = asked.lastOrNull().orEmpty()
                    val verifier = f["code_verifier"].orEmpty()
                    val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                    when {
                        f["code"] != "code-stub" || f["client_id"] != clientId || f["redirect_uri"] != a["redirect_uri"] ||
                            challenge != a["code_challenge"] || f["resource"] != "https://api.openai.com/v1" ->
                            "400 Bad Request" to """{"error":"invalid_grant","error_description":"the stub refused this exchange: $f"}"""
                        else -> "200 OK" to tokens(a["nonce"])
                    }
                }
                path == "/api/accounts/oauth/token" && f["grant_type"] == "refresh_token" -> synchronized(this) {
                    val refused = refuseRefresh
                    if (refused != null) refused to """{"error":"invalid_grant"}"""
                    else if (f["refresh_token"] != refresh || f["client_id"] != clientId) { staleRefreshes += f["refresh_token"].orEmpty(); "400 Bad Request" to """{"error":"invalid_grant"}""" }
                    else "200 OK" to tokens(null)
                }
                path == "/oauth/revoke" -> { revoked += f["token"].orEmpty(); "200 OK" to "" }
                bearer?.startsWith("Bearer chatgpt-access-") == true && path.endsWith("/models") -> "200 OK" to
                    """{"models":[{"slug":"stub-1","display_name":"Stub","visibility":"list"},{"slug":"stub-hidden","display_name":"Hidden","visibility":"hide"}]}"""
                bearer?.startsWith("Bearer chatgpt-access-") == true && path.endsWith("/responses") -> {
                    bearers += bearer.removePrefix("Bearer ")
                    planError?.let { return it }
                    val tools = Json.parseToJsonElement(body).jsonObject["tools"]?.jsonArray.orEmpty()
                    if (tools.any { (it.jsonObject["type"] as? JsonPrimitive)?.content == "function" })
                        "400 Bad Request" to """{"error":{"message":"the stub takes tools only in a namespace"}}"""
                    else null                                                   // namespaced: the Responses stream below
                }
                else -> null
            }
        }

        private fun form(text: String) = text.split("&").filter { "=" in it }.associate {
            java.net.URLDecoder.decode(it.substringBefore("="), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter("="), "UTF-8")
        }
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
        private const val WORK = "/data/data/io.github.king0james0.a0pocket/files/work"
        /** A 64 x 64 PNG in one colour, drawn with the standard library, and what James's model did with its cat. */
        private const val CAT = """python3 -c "import zlib, struct as s; c = lambda t, d: s.pack('>I', len(d)) + t + d + s.pack('>I', zlib.crc32(t + d)); """ +
            """open('cat.png', 'wb').write(bytes([137, 80, 78, 71, 13, 10, 26, 10]) + c(b'IHDR', s.pack('>IIBBBBB', 64, 64, 8, 2, 0, 0, 0)) + """ +
            """c(b'IDAT', zlib.compress((bytes(1) + bytes([255, 128, 0]) * 64) * 64)) + c(b'IEND', b''))"; """ +
            "echo milk > notes.txt; ln -sf ../a0lite/config/.a0lite/config.json secret.txt; \$A0LITE image \$PWD/cat.png"
        const val CAT_REPLY = "Here is your cat.\n\n![cat](sandbox:$WORK/cat.png)\n\n[Download the cat](sandbox:$WORK/cat.png)\n\n" +
            "The list is [notes.txt](notes.txt). The key is in $WORK/secret.txt."
        const val COMMAND = "ls; echo key-lines=$(env | grep -c STUB_API_KEY); seq 1 12"    // seq: output long enough to fold
        val FILE = ByteArray(3_000_000) { (it * 7).toByte() }
        /** L5's planted key:it must reach the stub, and no command, file or log. */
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
        private const val PAGE = """"url":"https://example.com/btc_(coin)","title":"BTC [today]""""
        private val SEARCH_OPENAI = listOf(
            """{"type":"response.output_item.added","output_index":0,"item":{"type":"web_search_call","id":"ws_1","status":"in_progress"}}""",
            """{"type":"response.web_search_call.searching","output_index":0,"item_id":"ws_1"}""",
            """{"type":"response.output_item.done","output_index":0,"item":{"type":"web_search_call","id":"ws_1","status":"completed","action":{"type":"search","query":"btc price"}}}""",
            """{"type":"response.output_text.delta","item_id":"msg_1","delta":"BTC is up today."}""",
            """{"type":"response.output_text.annotation.added","item_id":"msg_1","annotation":{"type":"url_citation","start_index":0,"end_index":3,$PAGE}}""",
            """{"type":"response.output_text.annotation.added","item_id":"msg_1","annotation":{"type":"url_citation","start_index":4,"end_index":6,$PAGE}}""",
            """{"type":"response.completed","response":{"usage":{"input_tokens":100,"output_tokens":20,"total_tokens":120}}}""",
        )
        /** What Claude's API must get back exactly as it came (the last piece of text and its citation joined). */
        const val CLAUDE_KEPT = """[{"type":"thinking","thinking":"look it up","signature":"sig-1"},""" +
            """{"type":"server_tool_use","id":"srvtoolu_1","name":"web_search","input":{"query":"btc price"}},""" +
            """{"type":"web_search_tool_result","tool_use_id":"srvtoolu_1","content":[{"type":"web_search_result",$PAGE,"encrypted_content":"enc-1","page_age":null}]},""" +
            """{"type":"text","text":"BTC is up today.","citations":[{"type":"web_search_result_location",$PAGE,"encrypted_index":"ei-1","cited_text":"BTC up"}]}]"""
        private fun claude(vararg blocks: String, stop: String) =
            listOf("""{"type":"message_start","message":{"usage":{"input_tokens":100,"output_tokens":1}}}""") + blocks +
                listOf("""{"type":"message_delta","delta":{"stop_reason":"$stop"},"usage":{"output_tokens":20}}""", """{"type":"message_stop"}""")
        private const val STOP = """{"type":"content_block_stop","index":0}"""
        private const val QUERY = """{"type":"content_block_start","index":0,"content_block":{"type":"server_tool_use","id":"srvtoolu_1","name":"web_search","input":{}}}"""
        private const val QUERY_1 = """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\"query\": \"btc"}}"""
        private const val QUERY_2 = """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":" price\"}"}}"""
        private val SEARCH_CLAUDE = claude(
            """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"look it up"}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig-1"}}""", STOP, QUERY, QUERY_1, QUERY_2, STOP,
            """{"type":"content_block_start","index":0,"content_block":{"type":"web_search_tool_result","tool_use_id":"srvtoolu_1","content":[{"type":"web_search_result",$PAGE,"encrypted_content":"enc-1","page_age":null}]}}""", STOP,
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"BTC is up today."}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"citations_delta","citation":{"type":"web_search_result_location",$PAGE,"encrypted_index":"ei-1","cited_text":"BTC up"}}}""", STOP,
            stop = "end_turn")
        /** A search and a function in one reply: the API waits with the search until the function's result is there. */
        private val SEARCH_MIXED = claude(QUERY, QUERY_1, QUERY_2, STOP,
            """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"toolu_1","name":"terminal","input":{}}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\"command\": \"echo mixed-ran\"}"}}""", STOP,
            stop = "tool_use")
        /** The names inside toolCall and toolResponse are not in Google's pages; the app only passes them on. */
        const val GEMINI_KEPT = """[{"toolCall":{"toolType":"GOOGLE_SEARCH_WEB","id":"t1","args":{"queries":["btc price"]}},"thoughtSignature":"sig-a"},""" +
            """{"toolResponse":{"toolType":"GOOGLE_SEARCH_WEB","id":"t1","response":{"ok":true}},"thoughtSignature":"sig-b"},{"text":"BTC is up today."}]"""
        private val SEARCH_GEMINI = listOf(
            """{"candidates":[{"content":{"role":"model","parts":${GEMINI_KEPT}}}]}""",
            """{"candidates":[{"content":{"role":"model","parts":[]},"finishReason":"STOP","groundingMetadata":{"webSearchQueries":["btc price"],"groundingChunks":[{"web":{"uri":"https://example.com/btc_(coin)","title":"BTC [today]"}}]}}],"usageMetadata":{"promptTokenCount":100,"totalTokenCount":120}}""",
        )
        private val GEMINI = listOf(
            """{"candidates":[{"content":{"role":"model","parts":[{"text":"Gemini stub answered."}]}}],"usageMetadata":{"promptTokenCount":100,"totalTokenCount":120}}""",
        )
    }
}
