package io.github.king0james0.a0pocket.api

import io.github.king0james0.a0pocket.api.models.PocketChanged
import io.github.king0james0.a0pocket.api.models.PocketChatId
import io.github.king0james0.a0pocket.api.models.PocketChatInfo
import io.github.king0james0.a0pocket.api.models.PocketCompacted
import io.github.king0james0.a0pocket.api.models.PocketChatOne
import io.github.king0james0.a0pocket.api.models.PocketChats
import io.github.king0james0.a0pocket.api.models.PocketDeleted
import io.github.king0james0.a0pocket.api.models.PocketErrorAnswer
import io.github.king0james0.a0pocket.api.models.PocketHealth
import io.github.king0james0.a0pocket.api.models.PocketHistory
import io.github.king0james0.a0pocket.api.models.PocketInboxPage
import io.github.king0james0.a0pocket.api.models.PocketPaired
import io.github.king0james0.a0pocket.api.models.PocketPaused
import io.github.king0james0.a0pocket.api.models.PocketProjectOne
import io.github.king0james0.a0pocket.api.models.PocketProjects
import io.github.king0james0.a0pocket.api.models.PocketSchedule
import io.github.king0james0.a0pocket.api.models.PocketSent
import io.github.king0james0.a0pocket.api.models.PocketSession
import io.github.king0james0.a0pocket.api.models.PocketStopped
import io.github.king0james0.a0pocket.api.models.PocketTaskId
import io.github.king0james0.a0pocket.api.models.PocketTaskOne
import io.github.king0james0.a0pocket.api.models.PocketTasks
import io.github.king0james0.a0pocket.api.models.PocketTz
import io.github.king0james0.a0pocket.api.models.PocketUnpaired
import io.github.king0james0.a0pocket.api.models.PocketUnread
import io.github.king0james0.a0pocket.api.models.PocketUploaded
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
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.io.InputStream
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
        const val CONTRACT = "1.2"
        const val PREFIX = "/api/plugins/a0_pocket/v1/"
        const val MAX_UPLOAD = 500L * 1024 * 1024        // the plugin's attachment_upload limit since 0.1.1
        val json = Json { ignoreUnknownKeys = true }
        private val JSON_TYPE = "application/json".toMediaType()
        private val OCTETS = "application/octet-stream".toMediaType()
    }

    suspend fun health() = get("health", PocketHealth.serializer(), keyed = false)

    suspend fun pair(code: String, deviceName: String, appVersion: String) = post("pair", buildJsonObject {
        put("code", code); put("device_name", deviceName); put("app_version", appVersion)
    }, PocketPaired.serializer(), keyed = false)

    suspend fun session() = get("session", PocketSession.serializer())

    suspend fun unpair() = post("unpair", JsonObject(emptyMap()), PocketUnpaired.serializer())

    suspend fun clientInfo(tz: String) = post("client_info", buildJsonObject { put("tz", tz) }, PocketTz.serializer())

    suspend fun chatsList() = get("chats_list", PocketChats.serializer())

    /** (1.2) With [project], the chat starts in that Agent Zero project. */
    suspend fun chatCreate(project: String? = null) = post("chat_create",
        buildJsonObject { if (project != null) put("project", project) }, PocketChatOne.serializer())

    /** (1.2) Agent Zero's projects; `409 feature_unavailable` when its folder view (`_sidebar_folders`) is off. */
    suspend fun projectsList() = get("projects_list", PocketProjects.serializer())

    suspend fun projectCreate(title: String, description: String, color: String) = post("project_create",
        buildJsonObject { put("title", title); put("description", description); put("color", color) },
        PocketProjectOne.serializer())

    suspend fun chatDelete(contextId: String) =
        post("chat_delete", buildJsonObject { put("context_id", contextId) }, PocketChatId.serializer())

    suspend fun chatHistory(contextId: String, limit: Int = 50, beforeNo: Int? = null) =
        get("chat_history?context_id=${enc(contextId)}&limit=$limit" + (beforeNo?.let { "&before_no=$it" } ?: ""),
            PocketHistory.serializer())

    suspend fun chatSend(contextId: String?, text: String, attachments: List<String> = emptyList()) =
        post("chat_send", sendBody(contextId, text, attachments), PocketSent.serializer())

    /** "Send now": the text joins the running turn (CONTRACT `chat_intervene`). */
    suspend fun chatIntervene(contextId: String, text: String, attachments: List<String> = emptyList()) =
        post("chat_intervene", sendBody(contextId, text, attachments), PocketSent.serializer())

    suspend fun chatPause(contextId: String, paused: Boolean) = post("chat_pause", buildJsonObject {
        put("context_id", contextId); put("paused", paused)
    }, PocketPaused.serializer())

    suspend fun chatStop(contextId: String) =
        post("chat_stop", buildJsonObject { put("context_id", contextId) }, PocketStopped.serializer())

    /** (1.1) The chat menu and gauge. A 0.1.x plugin has no such route: Agent Zero's own 404. */
    suspend fun chatInfo(contextId: String) = get("chat_info?context_id=${enc(contextId)}", PocketChatInfo.serializer())

    /** (1.1) EXACTLY ONE change: [field] is name, pinned, archived, agent_profile or model_preset (JsonNull = default). */
    suspend fun chatUpdate(contextId: String, field: String, value: kotlinx.serialization.json.JsonElement) =
        post("chat_update", buildJsonObject { put("context_id", contextId); put(field, value) }, PocketChatInfo.serializer())

    /** (1.1) [action] is `stats` (the confirm step's numbers) or `compact`. */
    suspend fun chatCompact(contextId: String, action: String) = post("chat_compact", buildJsonObject {
        put("context_id", contextId); put("action", action)
    }, PocketCompacted.serializer())

    /**
     * A file of [size] bytes, streamed from [open] with a Content-Length (a chunked body is 411); at most
     * [MAX_UPLOAD] (413). Streamed, not read into memory: a 500 MB video does not fit in the app's memory.
     * One-shot: OkHttp never sends it a second time by itself (a repeat is a second copy on the server).
     * [sent] gets the bytes sent so far.
     */
    suspend fun attachmentUpload(contextId: String, filename: String, size: Long, sent: (Long) -> Unit = {},
                                 open: () -> InputStream) = call(
        request("attachment_upload?context_id=${enc(contextId)}&filename=${enc(filename)}", keyed = true)
            .post(object : RequestBody() {
                override fun contentType() = OCTETS
                override fun contentLength() = size
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) {
                    open().source().use { src ->
                        val buf = okio.Buffer()
                        var done = 0L
                        while (true) {
                            val n = src.read(buf, 64 * 1024)
                            if (n < 0) break
                            sink.write(buf, n)
                            done += n
                            sent(done)
                        }
                    }
                }
            }).build(),
        PocketUploaded.serializer(),
    )

    /** A keyed GET of one attachment: the caller reads the body (a picture, audio, a file). */
    fun attachmentRequest(contextId: String, name: String): Request =
        request("attachment_get?context_id=${enc(contextId)}&name=${enc(name)}", keyed = true).get().build()

    /** B4: a keyed GET of one file Agent Zero names in a reply, by its server path (`files_get`). */
    fun filesRequest(path: String): Request = request("files_get?path=${enc(path)}", keyed = true).get().build()

    private fun sendBody(contextId: String?, text: String, attachments: List<String>) = buildJsonObject {
        if (contextId != null) put("context_id", contextId)
        put("text", text)
        if (attachments.isNotEmpty()) putJsonArray("attachments") { attachments.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
    }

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

    suspend fun tasksList() = get("tasks_list", PocketTasks.serializer())

    suspend fun taskGet(taskId: String) = get("task_get?task_id=${enc(taskId)}", PocketTaskOne.serializer())

    /** The phone never sends a time zone: the task runs in the zone of `client_info` (CONTRACT). */
    suspend fun taskCreate(name: String, prompt: String, schedule: PocketSchedule) = post("task_create", buildJsonObject {
        put("name", name); put("prompt", prompt)
        put("schedule", buildJsonObject {
            put("minute", schedule.minute); put("hour", schedule.hour); put("day", schedule.day)
            put("month", schedule.month); put("weekday", schedule.weekday)
        })
    }, PocketTaskOne.serializer())

    suspend fun taskRun(taskId: String) = post("task_run", taskBody(taskId), PocketTaskOne.serializer())

    suspend fun taskEnable(taskId: String) = post("task_enable", taskBody(taskId), PocketTaskOne.serializer())

    suspend fun taskDisable(taskId: String) = post("task_disable", taskBody(taskId), PocketTaskOne.serializer())

    suspend fun taskDelete(taskId: String) = post("task_delete", taskBody(taskId), PocketTaskId.serializer())

    private fun taskBody(taskId: String) = buildJsonObject { put("task_id", taskId) }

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

    /**
     * A lost network is a PocketApiException too (`no_connection`), so every caller's one catch covers it. An
     * untrusted certificate keeps its own code (`tls_untrusted`): "check the network" would hide its cause. Only a
     * handshake that failed on a certificate counts; a TLS line cut mid-way is a lost network.
     */
    private suspend fun <T> call(req: Request, s: KSerializer<T>): T = withContext(Dispatchers.IO) {
        val response = try {
            http.newCall(req).execute()
        } catch (e: IOException) {
            val untrusted = e is javax.net.ssl.SSLHandshakeException && generateSequence<Throwable>(e) { it.cause }
                .any { it is java.security.cert.CertificateException || it is java.security.cert.CertPathValidatorException }
            throw if (untrusted) PocketApiException(0, "tls_untrusted", "This phone does not trust the server's HTTPS certificate.")
            else PocketApiException(0, "no_connection", "The server cannot be reached. Check the network.")
        }
        response.use { r ->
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
