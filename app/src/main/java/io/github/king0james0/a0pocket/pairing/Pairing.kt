package io.github.king0james0.a0pocket.pairing

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.PocketPaired
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import java.net.URI

/**
 * A3: pairing, as CONTRACT.md "Pairing" and "POST pair" say. No Android type here, so the unit tests run it
 * on the JVM. The Keystore half is [ServerStore].
 */
object Pairing {
    /** The QR's format version (CONTRACT: `"a0pocket": 1`; an app refuses another number). */
    const val QR_FORMAT = 1

    /** The sentence for an `http://` address, on the QR path and the typed path alike. */
    const val HTTP_REFUSED = "This address starts with http://. A0 Pocket needs https://. " +
        "Reach your Agent Zero over HTTPS: with Tailscale's HTTPS, or a reverse proxy that has a certificate."

    data class Target(val url: String, val code: String)

    class Refused(message: String) : Exception(message)

    /** The QR's JSON: `{"a0pocket": 1, "url": "https://host:port", "code": "ABCD-EFGH"}`. */
    fun qr(text: String): Result<Target> = runCatching {
        val o = runCatching { Json.parseToJsonElement(text.trim()).jsonObject }.getOrNull()
            ?: throw Refused("This is not an A0 Pocket code. Scan the code on the A0 Pocket page in Agent Zero.")
        val format = o["a0pocket"]?.jsonPrimitive?.intOrNull
            ?: throw Refused("This is not an A0 Pocket code. Scan the code on the A0 Pocket page in Agent Zero.")
        if (format != QR_FORMAT) throw Refused("This code is for another version of A0 Pocket. Update the app.")
        val url = url(o["url"]?.jsonPrimitive?.content.orEmpty()).getOrThrow()
        Target(url, code(o["code"]?.jsonPrimitive?.content.orEmpty()).getOrThrow())
    }

    /** A typed address: https only ([http] says why). No scheme gets `https://`. A trailing `/` goes. */
    fun url(typed: String, http: String = HTTP_REFUSED): Result<String> = runCatching {
        val t = typed.trim().trimEnd('/')
        if (t.isEmpty()) throw Refused("Type the address from the A0 Pocket page.")
        val full = if ("://" in t) t else "https://$t"
        val u = runCatching { URI(full) }.getOrNull() ?: throw Refused("This address is not valid.")
        if (!u.scheme.equals("https", ignoreCase = true)) throw Refused(http)
        if (u.host.isNullOrEmpty()) throw Refused("This address has no server name.")
        if (u.rawQuery != null || u.rawFragment != null) throw Refused("Type only the address, with no ? or # part.")
        full
    }

    /** A typed code, by the server's own rule: letters and digits only, upper case, O = 0, I and L = 1. */
    fun code(typed: String): Result<String> = runCatching {
        val c = typed.uppercase().filter { it.isLetterOrDigit() }.replace('O', '0').replace('I', '1').replace('L', '1')
        if (c.length != 8) throw Refused("The code has 8 letters and digits, like ABCD-EFGH.")
        c.substring(0, 4) + "-" + c.substring(4)
    }

    /**
     * `POST pair`, then [keep] gets the address and the `<device_id>.<key>` header value. Nothing is kept when the
     * server says no.
     */
    suspend fun pair(
        target: Target, http: OkHttpClient, deviceName: String, appVersion: String, keep: (url: String, key: String) -> Unit,
    ): PocketPaired {
        val paired = PocketApi(target.url, { null }, http).pair(target.code, deviceName.take(60), appVersion)
        keep(target.url, "${paired.deviceId}.${paired.key}")
        return paired
    }

    /** The one sentence a person sees. A server refusal shows the server's own sentence (plan A3). */
    fun problem(e: Throwable): String = when (e) {
        is Refused -> e.message.orEmpty()
        is PocketApiException -> when {
            e.code == "http_404" -> "This server has no A0 Pocket plugin, or its plugin is too old. Install or update it in Agent Zero."
            e.code.startsWith("http_") -> "The server answered ${e.status}. Check the address."
            e.code == "no_connection" -> "The phone could not reach this address. Check the address and the phone's network."
            else -> e.message
        }
        else -> "Pairing failed: ${e.message ?: e::class.simpleName}."
    }
}
