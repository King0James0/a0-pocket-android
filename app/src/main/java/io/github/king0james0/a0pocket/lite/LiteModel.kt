package io.github.king0james0.a0pocket.lite

import android.content.Context
import android.content.SharedPreferences
import android.net.http.X509TrustManagerExtensions
import io.github.king0james0.a0pocket.pairing.Pairing
import io.github.king0james0.a0pocket.util.LogCollector
import io.github.king0james0.a0pocket.util.Sealed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.jsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.URI
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKey
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.X509TrustManager

/**
 * L5: the model A0 Lite uses on this phone. The provider, its address, the model and the key are kept as ONE text
 * sealed with a Keystore key of their own, in a file out of every backup. A0 Lite gets them in its own process before
 * Python starts ([A0Lite.prepare]): the address and the model in its config.json, the key only in that process's
 * environment, which never reaches a command (pocket.py drops every variable named like a key from the shell).
 */
object LiteModel {
    enum class Kind(val id: String, val label: String, val url: String) {
        CLAUDE("anthropic", "Claude", "https://api.anthropic.com/v1"),          // A0 Lite's bundled plugin a0lite/anthropic
        OPENAI("openai", "OpenAI", "https://api.openai.com/v1"),                // through responses.py (P-1 = A)
        CHATGPT("chatgpt", "ChatGPT plan", "https://api.openai.com/v1"),        // L6: signed in, no key (ChatGpt.kt)
        GEMINI("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta"),   // the bundled plugin a0lite/gemini
        GROK("xai", "Grok", "https://api.x.ai/v1"),                             // A0 Lite's own `xai` entry
        OWN("own", "Own server", ""),                                           // any chat-completions server
        PHONE("phone", "This phone", "");                                       // X2: PhoneModel; its address is made at each start

        /** Where A0 Lite reads the key: `$<NAME>_API_KEY` (its extensions/llm.py). */
        val variable get() = id.uppercase() + "_API_KEY"
        /** G1: who bills a picture. pictures.py has the same names. */
        val company get() = if (this == GEMINI) "Google" else label
    }

    /** G1: [own] = the key given for pictures alone; [always] = the company that may bill pictures without a question. */
    data class Pictures(val own: Choice? = null, val always: Kind? = null)

    /** The companies that make pictures with an API key. A ChatGPT plan does not. */
    val PAINTERS = listOf(Kind.GEMINI, Kind.OPENAI)

    /** [cert]: the one certificate (base64) the user trusts for a model server on this phone, X1; "" = the system decides. */
    data class Choice(val kind: Kind, val url: String, val model: String, val key: String, val cert: String = "")

    class Refused(val status: Int, val said: String) : Exception("$status $said")

    /** X1: a server on this phone that shows a certificate of its own, [cert]; [changed]: another one was trusted before. */
    class Untrusted(val cert: String, val changed: Boolean) : CertificateException("not trusted")

    /** The same sentence as pocket.py's HTTP, which refuses such an address again in Python. */
    const val HTTP_REFUSED = "This address starts with http://. A0 Pocket needs https://. " +
        "Put your model server behind HTTPS: Tailscale's HTTPS, or a reverse proxy that has a certificate."
    /** X1: the one address that may be http: this phone itself. pocket.py has the same rule (LOCAL). */
    private val LOCAL_HTTP = Regex("^http(://127\\.0\\.0\\.1(:\\d+)?(/.*)?)$", RegexOption.IGNORE_CASE)
    private val LOCALHOST = Regex("^(https?://)?localhost([:/].*)?$", RegexOption.IGNORE_CASE)
    const val LOCAL_OPEN = "Can your model app use https? If it can, turn that on and type https:// here. It is safer. " +
        "Any app on this phone can reach this model through the open http address."
    const val NOT_LOCALHOST = "Type 127.0.0.1 in place of localhost."
    const val NOBODY = "No model answers at this address. Is your model app running?"
    const val OWN_CERT = "This model server uses its own certificate. Trust it only if it is your model app on this phone."
    /** The same sentence as pocket.py's CHANGED. */
    const val CHANGED_CERT = "The certificate changed since you trusted it. Trust the new one only if you changed your model app."
    /** The `anthropic-version` header of the pinned A0 Lite's a0lite/anthropic plugin, so "Test" asks as it does. */
    const val ANTHROPIC_VERSION = "2026-10-21"

    private const val LOCAL = "127.0.0.1"
    private const val FILE = "a0pocket_model"
    private const val K_SEALED = "sealed"
    private const val ALIAS = "a0pocket_model"
    private const val TAG = "LiteModel"

    private var prefs: SharedPreferences? = null
    /** The sealing key and its removal: Android Keystore on the phone; a JVM unit test gives a plain AES key. */
    internal var secret: () -> SecretKey = { Sealed.key(ALIAS) }
    internal var dropSecret: () -> Unit = { Sealed.drop(ALIAS) }
    /** The address of a named provider: its own; a test gives a stub's. */
    internal var base: (Kind) -> String = { it.url }
    internal var http: OkHttpClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()

    private val _saved = MutableStateFlow<Choice?>(null)
    /** The choice in use. */
    val saved: StateFlow<Choice?> = _saved
    private val _kept = MutableStateFlow<List<Choice>>(emptyList())
    /** U3: every choice that is set up, one of a kind; [saved] is one of them, or none is in use. */
    val kept: StateFlow<List<Choice>> = _kept
    private val _pictures = MutableStateFlow(Pictures())
    val pictures: StateFlow<Pictures> = _pictures

    /** G1: whose key makes pictures: the one given for them, else the chat model's, else another kept one; null = none. */
    fun picturesBy(): Choice? = _pictures.value.own
        ?: (listOfNotNull(_saved.value) + _kept.value).firstOrNull { it.kind in PAINTERS && it.key.isNotEmpty() }

    fun savePictures(pictures: Pictures) =
        if (pictures.own == null && _kept.value.isEmpty()) clear() else keep(_saved.value, _kept.value, pictures)

    /** At start, in both of the app's processes. */
    fun init(context: Context) = init(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    internal fun init(prefs: SharedPreferences) {
        this.prefs = prefs
        val sealed = prefs.getString(K_SEALED, null)
        val (used, all, pictures) = sealed?.let {
            runCatching { decode(Sealed.open(it, secret())) }.onFailure {
                LogCollector.w(TAG, "the kept model could not be opened (${it::class.simpleName}); set it again")
                clear()
            }.getOrNull()
        } ?: Triple(null, emptyList(), Pictures())
        _saved.value = used
        _kept.value = all
        _pictures.value = pictures
    }

    /** Keeps [choice], in the place of another one of its kind, and puts it in use. */
    fun save(choice: Choice) = keep(choice, (_kept.value.filter { it.kind != choice.kind } + choice).sortedBy { it.kind })

    /** "Remove key": this kind's choice goes; with the last key the sealed text AND its Keystore key go. */
    fun remove(kind: Kind) {
        val rest = _kept.value.filter { it.kind != kind }
        if (rest.isEmpty() && _pictures.value.own == null) clear() else keep(_saved.value?.takeIf { it.kind != kind }, rest)
    }

    fun clear() {
        prefs?.edit()?.remove(K_SEALED)?.commit()
        runCatching { dropSecret() }
        _saved.value = null
        _kept.value = emptyList()
        _pictures.value = Pictures()
    }

    private fun keep(used: Choice?, all: List<Choice>, pictures: Pictures = _pictures.value) {
        check(checkNotNull(prefs).edit().putString(K_SEALED, Sealed.seal(encode(used, all, pictures), secret())).commit()) { "the model could not be kept" }
        _saved.value = used
        _kept.value = all
        _pictures.value = pictures
    }

    fun isLocalHttp(typed: String) = LOCAL_HTTP.matches(typed.trim())

    /** The address "Test" and A0 Lite use: a named provider's own; for an own server the typed one, https only but on this phone. */
    fun address(kind: Kind, typed: String): Result<String> {
        if (kind != Kind.OWN) return Result.success(base(kind))
        if (typed.isBlank()) return Result.failure(Pairing.Refused("Type your model server's address, like https://host/v1."))
        if (LOCALHOST.matches(typed.trim())) return Result.failure(Pairing.Refused(NOT_LOCALHOST))
        val local = LOCAL_HTTP.find(typed.trim()) ?: return Pairing.url(typed, HTTP_REFUSED)
        return Pairing.url("https" + local.groupValues[1]).map { "http" + it.removePrefix("https") }
    }

    /**
     * X1: the client for a server on this phone. What the system trusts stays trusted; else only the certificate [cert] is,
     * compared byte for byte, so a changed one is refused. The pin goes into no store and is for 127.0.0.1 alone.
     */
    internal fun local(cert: String): OkHttpClient {
        val system = checkNotNull(http.x509TrustManager)
        fun pinned(c: Certificate) = Base64.getEncoder().encodeToString(c.encoded).let { if (it == cert) null else it }
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("no client certificates")
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val other = pinned(chain[0]) ?: return
                try {
                    X509TrustManagerExtensions(system).checkServerTrusted(chain, authType, LOCAL)
                } catch (_: CertificateException) {
                    throw Untrusted(other, changed = cert.isNotEmpty())
                }
            }
        }
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        return http.newBuilder().sslSocketFactory(tls.socketFactory, trust)
            .hostnameVerifier { host, session -> pinned(session.peerCertificates[0]) == null || http.hostnameVerifier.verify(host, session) }.build()
    }

    fun untrusted(e: Throwable): Untrusted? = generateSequence(e) { it.cause }.filterIsInstance<Untrusted>().firstOrNull()

    /** A certificate's SHA-256 as other tools show it: pairs of hex digits with colons. */
    fun fingerprint(cert: String): String = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(cert)).joinToString(":") { "%02X".format(it) }

    /** [models] for a choice; a ChatGPT plan asks with its sign-in. */
    suspend fun offered(c: Choice): List<String> {
        val key = if (c.kind != Kind.CHATGPT) c.key else withContext(Dispatchers.IO) { ChatGpt.access() } ?: throw ChatGpt.Refused("Continue with ChatGPT first.")
        return models(c.kind, c.url, key, c.cert)
    }

    /** "Test": the provider's list of models, by ONE GET with the headers A0 Lite sends. No tokens are spent. */
    suspend fun models(kind: Kind, url: String, key: String, cert: String = ""): List<String> = withContext(Dispatchers.IO) {
        val http = if (URI(url).host == LOCAL) local(cert) else http
        val path = when (kind) { Kind.CLAUDE -> "/models?limit=1000"; Kind.GEMINI -> "/models?pageSize=1000"; else -> "/models" }
        val request = Request.Builder().url(url.trimEnd('/') + path).header("User-Agent", "a0pocket")
        when {
            kind == Kind.GEMINI -> request.header("x-goog-api-key", key)
            key.isNotEmpty() -> request.header("Authorization", "Bearer $key")
        }
        if (kind == Kind.CLAUDE) request.header("anthropic-version", ANTHROPIC_VERSION)
        http.newCall(request.build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw Refused(r.code, said(text))
            names(kind, text)
        }
    }

    /**
     * The model ids in a model list: `data[].id`; for Gemini the `models[]` that can generate content; for a ChatGPT
     * plan the `models[]` meant to be listed, by `slug`, in the server's order.
     */
    internal fun names(kind: Kind, text: String): List<String> {
        val o = Json.parseToJsonElement(text).jsonObject
        if (kind == Kind.CHATGPT) return (o["models"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.str("visibility") == "list" }.mapNotNull { it.str("slug") }
        val rows = (o[if (kind == Kind.GEMINI) "models" else "data"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return if (kind == Kind.GEMINI) rows.filter { r -> (r["supportedGenerationMethods"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.contentOrNull == "generateContent" } }
            .mapNotNull { r -> r.str("name")?.removePrefix("models/") }.sorted()
        else rows.mapNotNull { it.str("id") }.sorted()
    }

    /** What the provider said in its error, in its own words: `error.message`, a plain `error`, or the start of the body. */
    internal fun said(text: String): String {
        val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        val error = o?.get("error")
        return (error as? JsonObject)?.str("message") ?: (error as? JsonPrimitive)?.contentOrNull ?: o?.str("message") ?: text.take(200).trim()
    }

    /** The one sentence a person sees after "Test". */
    fun problem(kind: Kind, url: String, e: Throwable): String {
        val host = runCatching { URI(url).host }.getOrNull() ?: url
        untrusted(e)?.let { return "${if (it.changed) CHANGED_CERT else OWN_CERT} Fingerprint (SHA-256): ${fingerprint(it.cert)}" }
        if (host == LOCAL && e is ConnectException) return NOBODY
        return when (e) {
            is Pairing.Refused -> e.message.orEmpty()
            is Refused -> when (e.status) {
                401, 403 -> "${kind.label} refused the key (${e.status}): ${e.said} Check the key."
                404 -> "${kind.label} answered 404: there is no model list at this address. ${e.said}".trim()
                429 -> "${kind.label} answered 429: too many requests, or no credit left. ${e.said}".trim()
                else -> "${kind.label} answered ${e.status}: ${e.said}".trim()
            }
            is SSLException -> "The secure connection to $host failed: ${e.message}."
            is IOException -> "The phone could not reach $host" +              // the system's reason, when it says more than the host
                (e.message?.takeIf { it.isNotBlank() && it != host }?.let { " ($it)" } ?: "") + ". Check the address and the phone's network."
            else -> "The test failed: ${e.message ?: e::class.simpleName}."
        }
    }

    /** A0 Lite's config.json with this choice: the provider, the model and the provider's address. Never the key. */
    fun configure(config: JsonObject, c: Choice): JsonObject {
        val providers = (config["providers"] as? JsonObject).orEmpty()
        val mine = (providers[c.kind.id] as? JsonObject).orEmpty() + buildMap {
            put("url", JsonPrimitive(c.url))
            if (c.kind == Kind.OWN || c.kind == Kind.PHONE) put("title", JsonPrimitive(c.kind.label))
            if (c.kind == Kind.OPENAI) put("api", JsonPrimitive("responses"))
            if (c.kind == Kind.CLAUDE) put("api", JsonPrimitive("claude"))
            if (c.kind == Kind.GEMINI) put("api", JsonPrimitive("google"))
            if (c.kind == Kind.CHATGPT) { put("title", JsonPrimitive("ChatGPT plan")); put("api", JsonPrimitive("chatgpt")) }
        }
        // "context": an older version set A0 Lite's own limits here for the phone model; pocket.py's `fitted` cuts for it now
        return JsonObject(config - "context" + mapOf(
            "provider" to JsonPrimitive(c.kind.id),
            "model" to JsonPrimitive(c.model),
            "providers" to JsonObject(providers + (c.kind.id to JsonObject(mine))),
        ))
    }

    /** The config.json once no model is set: [configure]'s last choice goes, or A0 Lite would still call it (James, 2026-12-22). */
    fun without(config: JsonObject): JsonObject =
        if (Kind.entries.any { it.id == config.str("provider") }) JsonObject(config - setOf("provider", "model", "context")) else config

    private fun encode(used: Choice?, all: List<Choice>, pictures: Pictures) = buildJsonObject {
        fun one(c: Choice) = buildJsonObject { put("kind", c.kind.name); put("url", c.url); put("model", c.model); put("key", c.key); put("cert", c.cert) }
        put("used", used?.kind?.name)
        putJsonArray("models") { all.forEach { add(one(it)) } }
        pictures.own?.let { put("pictures", one(it)) }
        pictures.always?.let { put("always", it.name) }
    }.toString()

    private fun decode(text: String): Triple<Choice?, List<Choice>, Pictures> {
        fun choice(o: JsonObject) = Choice(Kind.valueOf(o.str("kind")!!), o.str("url")!!, o.str("model")!!, o.str("key")!!, o.str("cert").orEmpty())
        val o = Json.parseToJsonElement(text).jsonObject
        val all = (o["models"] ?: return choice(o).let { Triple(it, listOf(it), Pictures()) }).jsonArray.map { choice(it.jsonObject) }   // up to 0.3.1: one choice, bare
        val pictures = Pictures((o["pictures"] as? JsonObject)?.let(::choice), o.str("always")?.let(Kind::valueOf))
        return Triple(all.find { it.kind.name == o.str("used") }, all, pictures)
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
}
