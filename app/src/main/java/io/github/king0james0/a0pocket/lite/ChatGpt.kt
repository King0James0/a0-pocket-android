package io.github.king0james0.a0pocket.lite

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.withStarted
import io.github.king0james0.a0pocket.pairing.Pairing
import io.github.king0james0.a0pocket.util.Sealed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import okhttp3.FormBody
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKey

/**
 * L6: "Sign in with ChatGPT" on OpenAI's open-source track (developers.openai.com/siwc/token-sharing-open-source, read
 * 2026-12-20): a ChatGPT Plus or Pro plan pays for A0 Lite's requests instead of an API key. The system browser signs
 * in and comes back to a listener on 127.0.0.1 in this app. The tokens are sealed like the model's key, in a file of
 * their own; an access token lasts an hour and is renewed here, one renewal at a time across both of the app's
 * processes (the refresh token rotates). Signing out revokes the session and keeps the issued client id.
 */
object ChatGpt {
    const val NAME = "A0 Pocket"                                          // agent_name_hint, the same everywhere
    const val USAGE = "https://chatgpt.com/settings/usage"
    const val PLAN_SCOPE = "chatgpt.tokens.use.direct"
    const val SCOPES = "openid profile email offline_access resource.invoke $PLAN_SCOPE"
    const val NEW_CLIENT = "dynamic_agent_client"
    private const val RESOURCE = "https://api.openai.com/v1"
    private const val ALIAS = "a0pocket_chatgpt"

    /** One ChatGPT account's registration and tokens; the tokens are empty after a sign-out. */
    data class Account(
        val clientId: String, val sub: String, val email: String, val idToken: String,
        val access: String, val refresh: String, val expires: Long, val scopes: List<String>,
    ) {
        val signedIn get() = refresh.isNotEmpty()
        val plan get() = PLAN_SCOPE in scopes
        override fun toString() = "Account(clientId=$clientId, signedIn=$signedIn, scopes=$scopes)"   // never the tokens, in a log or a message
    }

    class Refused(message: String) : Exception(message)

    /** A sign-in under way: the address the browser opens, and what its answer must match. */
    class Attempt internal constructor(
        val url: String, internal val server: ServerSocket, internal val redirect: String, internal val state: String,
        internal val nonce: String, internal val verifier: String, internal val clientId: String?,
    )

    internal var auth = "https://auth.openai.com"                         // the issuer; a test gives a stub's
    internal var secret: () -> SecretKey = { Sealed.key(ALIAS) }
    internal var open: (Context, String) -> Unit = { c, url ->
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    private lateinit var dir: File
    private val _account = MutableStateFlow<Account?>(null)
    val account: StateFlow<Account?> = _account
    private var config: JsonObject? = null

    /** At start, in both processes. */
    fun init(context: Context) {
        dir = context.applicationContext.filesDir
        _account.value = runCatching { read() }.getOrNull()
    }

    private val sealedFile get() = File(dir, "a0pocket_chatgpt.sealed")

    /** This phone's stable, opaque host id (`urn:uuid:`), made once. */
    fun host(): String {
        val f = File(dir, "a0pocket_chatgpt.host")
        return f.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.startsWith("urn:uuid:") }
            ?: "urn:uuid:${UUID.randomUUID()}".also { f.writeText(it) }
    }

    /** The sign-in: the browser opens OpenAI's page, and its answer comes back to this app. */
    suspend fun signIn(context: Context): Account {
        val a = begin()
        open(context, a.url)
        return finish(a)
    }

    /** Starts the listener and makes the authorization address, with a fresh state, nonce and PKCE verifier. */
    internal fun begin(): Attempt {
        val server = runCatching { ServerSocket(1455, 1, InetAddress.getByName("127.0.0.1")) }
            .getOrElse { ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")) }   // only the port may change
        val redirect = "http://127.0.0.1:${server.localPort}/auth/callback"
        val saved = _account.value
        val state = random(); val nonce = random(); val verifier = random(48)
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val params = buildList {
            add("client_id" to (saved?.clientId ?: NEW_CLIENT))
            if (saved == null) add("agent_name_hint" to NAME)
            add("ext_agent_host_id" to host())
            if (saved != null && saved.idToken.isNotEmpty()) add("id_token_hint" to saved.idToken)
            if (saved != null && saved.email.isNotEmpty()) add("login_hint" to saved.email)
            if (saved != null && !saved.plan) add("prompt" to "consent")          // plan use was not allowed last time
            add("response_type" to "code"); add("redirect_uri" to redirect); add("scope" to SCOPES)
            add("resource" to RESOURCE); add("state" to state); add("nonce" to nonce)
            add("code_challenge_method" to "S256"); add("code_challenge" to challenge)
        }
        val url = "$auth/api/accounts/authorize?" + params.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        return Attempt(url, server, redirect, state, nonce, verifier, saved?.clientId)
    }

    /** Waits for the browser's answer (5 minutes), then exchanges the code, checks the ID token and the plan permission, and keeps the account. */
    internal suspend fun finish(a: Attempt): Account = withContext(Dispatchers.IO) {
        val answer = a.server.use { server ->
            server.soTimeout = 300_000
            val s = runCatching { server.accept() }.getOrElse { throw Refused("No answer came from the sign-in page in 5 minutes. Try again.") }
            s.use {
                val line = s.getInputStream().bufferedReader().readLine().orEmpty()     // GET /auth/callback?... HTTP/1.1
                val page = "<html><body><h2>Done.</h2><p>Go back to A0 Pocket.</p></body></html>"
                s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${page.length}\r\n" +
                    "Connection: close\r\n\r\n$page").toByteArray())
                val target = line.split(" ").getOrNull(1).orEmpty()
                if (target.substringBefore("?") != "/auth/callback") throw Refused("The sign-in came back to a wrong address. Try again.")
                query(target.substringAfter("?", ""))
            }
        }
        if (answer["state"] != a.state) throw Refused("The sign-in answer did not match this sign-in. Try again.")
        answer["error"]?.let {
            throw Refused(if (it == "access_denied") "ChatGPT plan use was not allowed. You can allow it in ChatGPT and sign in again."
                else "ChatGPT sign-in failed: $it ${answer["error_description"].orEmpty()}".trim())
        }
        val clientId = if (a.clientId == null) answer["client_id"]?.takeIf { it.isNotEmpty() && it != NEW_CLIENT }
            ?: throw Refused("ChatGPT did not finish the registration. Try again.")
        else a.clientId.also { if (answer["client_id"] != null && answer["client_id"] != it) throw Refused("ChatGPT answered for another registration. Try again.") }
        val code = answer["code"] ?: throw Refused("ChatGPT sent no sign-in code. Try again.")
        withTimeoutOrNull(300_000) { inFront() } ?: throw Refused("Go back to A0 Pocket within 5 minutes to finish the sign-in. Try again.")
        val tokens = form("$auth/api/accounts/oauth/token", "grant_type" to "authorization_code", "client_id" to clientId,
            "code" to code, "code_verifier" to a.verifier, "redirect_uri" to a.redirect, "resource" to RESOURCE)
        val claims = verify(tokens.str("id_token") ?: throw Refused("ChatGPT sent no ID token."), clientId, a.nonce)
        val sub = claims.str("sub") ?: throw Refused("The ID token names no account.")
        val scopes = tokens.str("scope").orEmpty().split(" ").filter { it.isNotEmpty() }
        keep(account(clientId, sub, claims.str("email").orEmpty(), tokens, scopes)).also {   // kept either way (errors-and-recovery)
            if (!it.plan) throw Refused(NO_PLAN)
        }
    }

    /**
     * Android blocks an app's network while it is in the background (measured on a phone and on the rig: APP_BACKGROUND),
     * and the browser is in front when its answer reaches the listener. So the code is exchanged once A0 Pocket is in
     * front again ("Go back to A0 Pocket"). A test that has no screen replaces this.
     */
    internal var inFront: suspend () -> Unit = { withContext(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.withStarted {} } }

    private const val NO_PLAN ="ChatGPT plan use was not allowed in this sign-in. Press Continue with ChatGPT to allow it, or use an API key."

    /** The access token for a request, renewed first when under 5 minutes are left; null when not signed in. */
    fun access(): String? = locked {
        val a = read()?.takeIf { it.signedIn } ?: return@locked null
        if (!a.plan) throw Refused(NO_PLAN)
        if (a.expires - System.currentTimeMillis() > 5 * 60_000) a.access else renew(a).access
    }

    private fun renew(a: Account): Account {
        val tokens = try {
            form("$auth/api/accounts/oauth/token", "grant_type" to "refresh_token", "client_id" to a.clientId,
                "refresh_token" to a.refresh, "resource" to RESOURCE)
        } catch (e: LiteModel.Refused) {
            if (e.status != 400 && e.status != 401) throw e                   // busy or down: the tokens stay
            keep(a.copy(idToken = "", access = "", refresh = "", expires = 0))     // the refresh token is dead
            throw Refused("Your ChatGPT sign-in has ended. Press Continue with ChatGPT to sign in again.")
        }
        val scopes = tokens.str("scope")?.split(" ")?.filter { it.isNotEmpty() } ?: a.scopes
        return keep(account(a.clientId, a.sub, a.email, tokens, scopes, a.idToken, a.refresh))
    }

    /** Sign out: the session is revoked at OpenAI, then the tokens go; the registration stays for the next sign-in. False: revocation not confirmed. */
    fun signOut(): Boolean = locked {
        val a = read() ?: return@locked true
        val revoked = a.refresh.isEmpty() || runCatching {
            val end = discovery().str("revocation_endpoint") ?: "$auth/api/accounts/oauth/revoke"
            form(end, "token" to a.refresh, "token_type_hint" to "refresh_token", "client_id" to a.clientId, json = false)
        }.isSuccess
        keep(a.copy(idToken = "", access = "", refresh = "", expires = 0))
        revoked
    }

    /** The ID token's claims, once its RS256 signature checks against OpenAI's published keys and its issuer, audience, expiry and nonce are right. */
    internal fun verify(token: String, clientId: String, nonce: String): JsonObject {
        val parts = token.split(".")
        if (parts.size != 3) throw Refused("The ID token is not valid.")
        val head = Json.parseToJsonElement(String(unb64(parts[0]))).jsonObject
        if (head.str("alg") != "RS256") throw Refused("The ID token is not signed as expected.")
        val keys = (get(discovery().str("jwks_uri") ?: throw Refused("OpenAI's key list was not found."))["keys"] as? JsonArray).orEmpty()
        val jwk = keys.mapNotNull { it as? JsonObject }.firstOrNull { it.str("kid") == head.str("kid") } ?: throw Refused("The ID token's key is not one of OpenAI's.")
        val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(BigInteger(1, unb64(jwk.str("n")!!)), BigInteger(1, unb64(jwk.str("e")!!))))
        val ok = Signature.getInstance("SHA256withRSA").run { initVerify(key); update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII)); verify(unb64(parts[2])) }
        if (!ok) throw Refused("The ID token's signature is wrong.")
        val claims = Json.parseToJsonElement(String(unb64(parts[1]))).jsonObject
        val aud = claims["aud"].let { (it as? JsonArray)?.mapNotNull { a -> (a as? JsonPrimitive)?.contentOrNull } ?: listOfNotNull((it as? JsonPrimitive)?.contentOrNull) }
        when {
            claims.str("iss") != auth -> throw Refused("The ID token comes from another issuer.")
            clientId !in aud -> throw Refused("The ID token is for another registration.")
            (claims.str("exp")?.toLongOrNull() ?: 0) * 1000 < System.currentTimeMillis() -> throw Refused("The ID token has expired. Sign in again.")
            claims.str("nonce") != nonce -> throw Refused("The ID token does not match this sign-in.")
        }
        return claims
    }

    private fun discovery(): JsonObject = config?.takeIf { it.str("issuer") == auth }
        ?: get("$auth/.well-known/openid-configuration").also { config = it }

    private fun get(url: String): JsonObject = LiteModel.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
        val text = r.body?.string().orEmpty()
        if (!r.isSuccessful) throw LiteModel.Refused(r.code, LiteModel.said(text))
        Json.parseToJsonElement(text).jsonObject
    }

    private fun form(url: String, vararg fields: Pair<String, String>, json: Boolean = true): JsonObject {
        val body = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        return LiteModel.http.newCall(Request.Builder().url(url).post(body).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw LiteModel.Refused(r.code, LiteModel.said(text))
            if (json) Json.parseToJsonElement(text).jsonObject else JsonObject(emptyMap())
        }
    }

    private fun account(clientId: String, sub: String, email: String, t: JsonObject, scopes: List<String>, idToken: String = "", refresh: String = "") = Account(
        clientId, sub, email, t.str("id_token") ?: idToken, t.str("access_token") ?: throw Refused("ChatGPT sent no access token."),
        t.str("refresh_token") ?: refresh, System.currentTimeMillis() + (t.str("expires_in")?.toLongOrNull() ?: 3600) * 1000, scopes)

    /** One renewal at a time: in this process, and across processes by a lock on a file. */
    private fun <T> locked(body: () -> T): T = synchronized(this) {
        RandomAccessFile(File(dir, "a0pocket_chatgpt.lock"), "rw").use { f -> f.channel.lock().use { body() } }
    }

    private fun read(): Account? = sealedFile.takeIf { it.isFile }?.let { decode(Sealed.open(it.readText(), secret())) }

    private fun keep(a: Account): Account {
        val tmp = File(dir, "a0pocket_chatgpt.sealed.tmp")
        tmp.writeText(Sealed.seal(encode(a), secret()))
        check(tmp.renameTo(sealedFile)) { "the ChatGPT sign-in could not be kept" }
        _account.value = a
        return a
    }

    private fun encode(a: Account) = buildJsonObject {
        put("client_id", a.clientId); put("sub", a.sub); put("email", a.email); put("id_token", a.idToken)
        put("access", a.access); put("refresh", a.refresh); put("expires", a.expires); putJsonArray("scopes") { a.scopes.forEach { add(it) } }
    }.toString()

    private fun decode(text: String): Account {
        val o = Json.parseToJsonElement(text).jsonObject
        return Account(o.str("client_id")!!, o.str("sub")!!, o.str("email").orEmpty(), o.str("id_token").orEmpty(), o.str("access").orEmpty(),
            o.str("refresh").orEmpty(), o.str("expires")?.toLongOrNull() ?: 0, (o["scopes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
    }

    private fun query(q: String) = q.split("&").filter { "=" in it }.associate {
        URLDecoder.decode(it.substringBefore("="), "UTF-8") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
    }

    private fun random(bytes: Int = 32) = b64(ByteArray(bytes).also { SecureRandom().nextBytes(it) })
    private fun b64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    private fun unb64(s: String) = Base64.getUrlDecoder().decode(s)
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    /** The one sentence a person sees when the sign-in fails. */
    fun problem(e: Throwable): String = when (e) {
        is Refused, is Pairing.Refused -> e.message.orEmpty()
        is LiteModel.Refused -> "ChatGPT sign-in failed (${e.status}): ${e.said}".trim()
        else -> LiteModel.problem(LiteModel.Kind.CHATGPT, auth, e)
    }
}
