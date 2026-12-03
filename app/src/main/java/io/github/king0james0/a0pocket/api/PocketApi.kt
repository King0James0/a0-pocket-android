package io.github.king0james0.a0pocket.api

import io.github.king0james0.a0pocket.api.models.PocketChanged
import io.github.king0james0.a0pocket.api.models.PocketDeleted
import io.github.king0james0.a0pocket.api.models.PocketErrorAnswer
import io.github.king0james0.a0pocket.api.models.PocketHealth
import io.github.king0james0.a0pocket.api.models.PocketHistory
import io.github.king0james0.a0pocket.api.models.PocketInboxPage
import io.github.king0james0.a0pocket.api.models.PocketPaired
import io.github.king0james0.a0pocket.api.models.PocketSent
import io.github.king0james0.a0pocket.api.models.PocketSession
import io.github.king0james0.a0pocket.api.models.PocketTz
import io.github.king0james0.a0pocket.api.models.PocketUnpaired
import io.github.king0james0.a0pocket.api.models.PocketUnread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

/** A refused or failed call: the server's code and sentence, or `http_<status>` for a non-JSON answer. */
class PocketApiException(
    val status: Int,
    val code: String,
    override val message: String,
    val retryAfterS: Int? = null,
) : Exception(message)

/**
 * The plugin's phone routes (CONTRACT.md). [baseUrl] is the paired server's `https://host:port`;
 * [key] gives `<device_id>.<key>`, or null before pairing (a keyed call then throws `not_paired`).
 */
class PocketApi(
    private val baseUrl: String,
    private val key: () -> String?,
    private val http: OkHttpClient = OkHttpClient(),
) {
    companion object {
        const val CONTRACT = "1.0"
        const val PREFIX = "/api/plugins/a0_pocket/v1/"
        val json = Json { ignoreUnknownKeys = true }
        private val JSON_TYPE = "application/json".toMediaType()
    }

    suspend fun health() = get("health", PocketHealth.serializer(), keyed = false)

    suspend fun pair(code: String, deviceName: String, appVersion: String) = post("pair", buildJsonObject {
        put("code", code); put("device_name", deviceName); put("app_version", appVersion)
    }, PocketPaired.serializer(), keyed = false)

    suspend fun session() = get("session", PocketSession.serializer())

    suspend fun unpair() = post("unpair", JsonObject(emptyMap()), PocketUnpaired.serializer())

    suspend fun clientInfo(tz: String) = post("client_info", buildJsonObject { put("tz", tz) }, PocketTz.serializer())

    suspend fun chatHistory(contextId: String, limit: Int = 50) =
        get("chat_history?context_id=${enc(contextId)}&limit=$limit", PocketHistory.serializer())

    suspend fun chatSend(contextId: String?, text: String) = post("chat_send", buildJsonObject {
        if (contextId != null) put("context_id", contextId)
        put("text", text)
    }, PocketSent.serializer())

    suspend fun inboxList(limit: Int = 50, beforeId: Long? = null) =
        get("inbox_list?limit=$limit" + (beforeId?.let { "&before_id=$it" } ?: ""), PocketInboxPage.serializer())

    suspend fun inboxUnreadCount() = get("inbox_unread_count", PocketUnread.serializer())

    suspend fun inboxMarkRead(ids: List<Long> = emptyList(), all: Boolean = false, contextId: String? = null) =
        post("inbox_mark_read", select(ids, all, contextId), PocketChanged.serializer())

    suspend fun inboxDelete(ids: List<Long> = emptyList(), all: Boolean = false) =
        post("inbox_delete", select(ids, all, null), PocketDeleted.serializer())

    private fun select(ids: List<Long>, all: Boolean, contextId: String?) = buildJsonObject {
        when {
            all -> put("all", true)
            contextId != null -> put("context_id", contextId)
            else -> putJsonArray("ids") { ids.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun request(name: String, keyed: Boolean): Request.Builder {
        val b = Request.Builder().url(baseUrl.trimEnd('/') + PREFIX + name).header("X-A0Pocket-Contract", CONTRACT)
        if (keyed) b.header("X-A0Pocket-Key", key() ?: throw PocketApiException(0, "not_paired", "This phone is not paired yet."))
        return b
    }

    private suspend fun <T> get(name: String, s: KSerializer<T>, keyed: Boolean = true): T =
        call(request(name, keyed).get().build(), s)

    private suspend fun <T> post(name: String, body: JsonObject, s: KSerializer<T>, keyed: Boolean = true): T =
        call(request(name, keyed).post(body.toString().toRequestBody(JSON_TYPE)).build(), s)

    private suspend fun <T> call(req: Request, s: KSerializer<T>): T = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (r.code == 200) {
                json.decodeFromString(s, text)
            } else {
                val e = runCatching { json.decodeFromString(PocketErrorAnswer.serializer(), text).error }.getOrNull()
                throw PocketApiException(
                    r.code, e?.code ?: "http_${r.code}", e?.message ?: "The server answered ${r.code}.",
                    e?.retryAfter ?: r.header("Retry-After")?.toIntOrNull(),
                )
            }
        }
    }
}
