package io.github.king0james0.a0pocket.demo

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.live.LiveSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * Demo mode (A10): a pretend plugin INSIDE the app, with invented data only. It answers the contract's
 * routes (CONTRACT.md) through [interceptor] and the live socket through [socket], so every real screen
 * runs unchanged on it. It answers only while demo mode is on; a real server's call passes through.
 */
object DemoServer {
    const val URL = "https://demo.a0pocket.invalid"
    const val KEY = "ph-demo00000000000.demo"
    private const val DEVICE = "ph-demo00000000000"

    private class Chat(val id: String, var name: String, val created: String) {
        val guid = UUID.randomUUID().toString()
        val messages = mutableListOf<JsonObject>()
        var version = 0
        var running = false
        var paused = false
        var last = created
    }

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val chats = mutableListOf<Chat>()
    private val tasks = mutableListOf<JsonObject>()
    private val inbox = mutableListOf<JsonObject>()
    private var nextRow = 1L
    private var listener: LiveSocket.Listener? = null
    private var subscribed: String? = null

    private fun now() = OffsetDateTime.now(ZoneId.systemDefault()).toString()
    private fun seconds() = System.currentTimeMillis() / 1000.0

    /** A fresh demo world: two chats, three tasks, two rows in the what-is-new list. */
    fun reset() = synchronized(lock) {
        chats.clear(); tasks.clear(); inbox.clear(); nextRow = 1
        chat("Plan a weekend walk").also {
            add(it, "user", "Find an easy walk near the lake for Saturday.")
            add(it, "assistant", "The lake loop is 6 km and flat. Start before 10 to miss the heat. Bring water: there is no cafe on the way.")
        }
        chat("Tomato watering").also {
            add(it, "user", "How often should I water tomatoes in pots?")
            add(it, "assistant", "Every morning in hot weather, every second day when it is cool. Water the soil, not the leaves.")
        }
        tasks += task("demo-task-news", "Morning summary", "idle", "0", "8", "*", "Three short lines about the day.")
        tasks += task("demo-task-plants", "Plant check", "idle", "0", "18", "1,4", "The basil needs water.")
        tasks += task("demo-task-off", "Weekly report", "disabled", "0", "9", "1", "")
        row("task_result", null, "demo-task-news", "Morning summary", "Three short lines about the day.", true)
        row("reply", chats[1].id, null, "Tomato watering", "Every morning in hot weather.", false)
    }

    private fun chat(name: String): Chat = Chat("demo" + UUID.randomUUID().toString().take(8), name, now()).also { chats.add(0, it) }

    private fun add(c: Chat, role: String, text: String, final: Boolean = true): JsonObject {
        val m = buildJsonObject {
            put("no", c.messages.size); put("id", UUID.randomUUID().toString()); put("role", role)
            put("content", text); put("timestamp", seconds()); put("final", final); putJsonArray("attachments") {}
        }
        c.messages += m; c.version += 1; c.last = now()
        return m
    }

    private fun task(uuid: String, name: String, state: String, minute: String, hour: String, weekday: String, result: String) =
        buildJsonObject {
            put("uuid", uuid); put("name", name); put("state", state); put("type", "scheduled")
            putJsonObject("schedule") {
                put("minute", minute); put("hour", hour); put("day", "*"); put("month", "*"); put("weekday", weekday)
                put("timezone", ZoneId.systemDefault().id)
            }
            put("last_run", if (result.isEmpty()) null else now()); put("next_run", null as String?)
            put("last_result_preview", result.take(300)); put("last_result_truncated", false); put("read_only", false)
            put("prompt", "Demo prompt for “$name”."); put("system_prompt", ""); put("last_result", result)
        }

    private fun row(kind: String, contextId: String?, taskUuid: String?, title: String, preview: String, read: Boolean) {
        inbox.add(0, buildJsonObject {
            put("id", nextRow++); put("kind", kind); put("context_id", contextId); put("task_uuid", taskUuid)
            put("title", title); put("preview", preview.take(300)); put("created_at", seconds()); put("read", read)
        })
    }

    // ------------------------------------------------------------------ the routes

    /** Demo mode on? A unit test sets it without Android preferences. */
    @Volatile var enabled: () -> Boolean = { ConfigManager.demoMode }

    /** Only a call to the demo's own address, and only in demo mode; every other call goes on unchanged. */
    val interceptor = Interceptor { chain ->
        val req = chain.request()
        if (!enabled() || req.url.host != URL.removePrefix("https://")) return@Interceptor chain.proceed(req)
        val name = req.url.encodedPath.removePrefix(PocketApi.PREFIX)
        val body = req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }
            ?.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?: JsonObject(emptyMap())
        val (code, out) = synchronized(lock) { answer(name, { req.url.queryParameter(it) }, body) }
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("demo")
            .body(out.toString().toResponseBody("application/json".toMediaType())).build()
    }

    private fun ok(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
        200 to buildJsonObject { put("ok", true); block() }

    private fun refuse(status: Int, code: String, message: String) =
        status to buildJsonObject { put("ok", false); putJsonObject("error") { put("code", code); put("message", message) } }

    private fun chatJson(c: Chat) = buildJsonObject {
        put("id", c.id); put("name", c.name); put("created_at", c.created); put("last_message", c.last)
        put("running", c.running); put("paused", c.paused); put("log_guid", c.guid); put("log_version", c.version)
        put("made_by_phone", true)
    }

    private fun summary(t: JsonObject) = JsonObject(t - setOf("prompt", "system_prompt", "last_result"))

    private fun answer(name: String, q: (String) -> String?, b: JsonObject): Pair<Int, JsonObject> {
        fun s(k: String) = b[k]?.jsonPrimitive?.contentOrNull
        fun chatOf(id: String?) = chats.firstOrNull { it.id == id }
        fun taskAt(id: String?) = tasks.indexOfFirst { it["uuid"]?.jsonPrimitive?.content == id }
        val noChat = refuse(404, "chat_not_found", "This chat does not exist on the server.")
        val noTask = refuse(404, "task_not_found", "No task has this id.")
        return when (name) {
            "health" -> ok { put("name", "a0 pocket plugin"); put("version", "demo"); put("contract", PocketApi.CONTRACT) }
            "session" -> ok {
                put("device_id", DEVICE); put("name", "Demo phone"); put("plugin", "demo")
                put("contract", PocketApi.CONTRACT); put("agent_zero", "demo")
            }
            "unpair" -> ok { put("device_id", DEVICE) }
            "client_info" -> ok { put("tz", s("tz") ?: "") }
            "chats_list" -> ok { put("chats", JsonArray(chats.map(::chatJson))) }
            "chat_create" -> ok { put("chat", chatJson(chat(""))) }
            "chat_delete" -> chatOf(s("context_id"))?.let { c -> chats.remove(c); ok { put("context_id", c.id) } } ?: noChat
            "chat_history" -> chatOf(q("context_id"))?.let { c ->
                val limit = q("limit")?.toIntOrNull()?.coerceIn(1, 200) ?: 50
                val before = q("before_no")?.toIntOrNull() ?: Int.MAX_VALUE
                ok {
                    put("context_id", c.id)
                    put("messages", JsonArray(c.messages.filter { it["no"]!!.jsonPrimitive.int < before }.takeLast(limit)))
                    put("log_guid", c.guid); put("log_version", c.version); put("running", c.running); put("paused", c.paused)
                }
            } ?: noChat
            "chat_send", "chat_intervene" -> {
                val text = s("text").orEmpty()
                val c = if (s("context_id") == null && name == "chat_send") chat(text.take(40)) else chatOf(s("context_id"))
                if (c == null) noChat else {
                    val intervened = c.running
                    val user = add(c, "user", text)
                    event(c, JsonObject(user + ("type" to JsonPrimitive("message")) + ("context_id" to JsonPrimitive(c.id))))
                    if (!intervened) reply(c, text)
                    ok {
                        put("context_id", c.id); put("message_id", user["id"]!!); put("intervened", intervened)
                        put("created", s("context_id") == null)
                    }
                }
            }
            "chat_pause" -> chatOf(s("context_id"))?.let { c ->
                c.paused = b["paused"]?.jsonPrimitive?.contentOrNull == "true"; state(c)
                ok { put("context_id", c.id); put("paused", c.paused) }
            } ?: noChat
            "chat_stop" -> chatOf(s("context_id"))?.let { c ->
                val was = c.running; c.running = false; state(c)
                ok { put("context_id", c.id); put("stopped", was) }
            } ?: noChat
            "attachment_upload" -> chatOf(q("context_id"))?.let { c ->
                ok {
                    put("context_id", c.id); put("name", "demo_" + (q("filename") ?: "file")); put("size", 0)
                    put("sha256", "0".repeat(64))
                }
            } ?: noChat
            "attachment_get", "files_get" -> refuse(404, "not_found", "Demo mode keeps no files.")
            "tasks_list" -> ok { put("tasks", JsonArray(tasks.map(::summary))) }
            "task_get" -> taskAt(q("task_id")).takeIf { it >= 0 }?.let { i -> ok { put("task", tasks[i]) } } ?: noTask
            "task_create" -> {
                val sch = b["schedule"]?.jsonObject
                val f = listOf("minute", "hour", "day", "month", "weekday").map { sch?.get(it)?.jsonPrimitive?.contentOrNull ?: "*" }
                if (s("name").isNullOrBlank() || s("prompt").isNullOrBlank()) refuse(400, "bad_request", "A task needs a name and a prompt.")
                else if (f.any { it.isBlank() || it.contains(' ') }) refuse(400, "bad_schedule", "Each schedule field is one cron value, such as 0, */15 or *.")
                else {
                    val t = JsonObject(task("demo-" + UUID.randomUUID().toString().take(8), s("name")!!, "idle", f[0], f[1], f[4], "") +
                        ("prompt" to JsonPrimitive(s("prompt"))))
                    tasks += t
                    ok { put("task", summary(t)) }
                }
            }
            "task_run", "task_enable", "task_disable" -> {
                val i = taskAt(s("task_id"))
                if (i < 0) noTask else {
                    val st = tasks[i]["state"]!!.jsonPrimitive.content
                    when {
                        name == "task_run" && st == "running" -> refuse(409, "task_busy", "The task is running now.")
                        name == "task_run" && st == "disabled" -> refuse(409, "task_disabled", "The task is turned off; turn it on first.")
                        name == "task_enable" && st == "running" -> refuse(409, "task_busy", "The task is running now.")
                        else -> {
                            val next = mapOf("task_run" to "running", "task_enable" to "idle", "task_disable" to "disabled")[name]!!
                            tasks[i] = JsonObject(tasks[i] + ("state" to JsonPrimitive(next)))
                            if (name == "task_run") finishRun(tasks[i]["uuid"]!!.jsonPrimitive.content)
                            ok { put("task", summary(tasks[i])) }
                        }
                    }
                }
            }
            "task_delete" -> taskAt(s("task_id")).takeIf { it >= 0 }?.let { i ->
                val id = tasks.removeAt(i)["uuid"]!!.jsonPrimitive.content
                ok { put("task_id", id) }
            } ?: noTask
            "inbox_list" -> {
                val before = q("before_id")?.toLongOrNull() ?: Long.MAX_VALUE
                val limit = q("limit")?.toIntOrNull()?.coerceIn(1, 100) ?: 50
                ok {
                    put("items", JsonArray(inbox.filter { it["id"]!!.jsonPrimitive.longOrNull!! < before }.take(limit)))
                    put("unread", unread())
                }
            }
            "inbox_unread_count" -> ok { put("unread", unread()) }
            "inbox_mark_read" -> {
                val pick = pick(b); var n = 0
                inbox.replaceAll { r -> if (pick(r) && r["read"]?.jsonPrimitive?.contentOrNull != "true") { n++; JsonObject(r + ("read" to JsonPrimitive(true))) } else r }
                ok { put("changed", n) }
            }
            "inbox_delete" -> {
                val pick = pick(b); val n = inbox.count(pick); inbox.removeAll(pick)
                ok { put("deleted", n) }
            }
            else -> refuse(404, "not_found", "Demo mode has no route $name.")
        }
    }

    private fun unread() = inbox.count { it["read"]?.jsonPrimitive?.contentOrNull != "true" }

    private fun pick(b: JsonObject): (JsonObject) -> Boolean {
        val ids = b["ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.longOrNull }?.toSet()
        val ctx = b["context_id"]?.jsonPrimitive?.contentOrNull
        val all = b["all"]?.jsonPrimitive?.contentOrNull == "true"
        return { r ->
            all || (ids != null && r["id"]!!.jsonPrimitive.longOrNull in ids) ||
                (ctx != null && r["context_id"]?.jsonPrimitive?.contentOrNull == ctx)
        }
    }

    // ------------------------------------------------------------------ the pretend agent

    private fun reply(c: Chat, prompt: String) {
        c.running = true; state(c)
        scope.launch {
            val words = DemoReplies.answer(prompt).split(" ")
            val id = UUID.randomUUID().toString()
            val no = synchronized(lock) { c.messages.size }
            var text = ""
            for ((n, w) in words.withIndex()) {
                delay(70)
                val part = if (n == 0) w else " $w"
                text += part
                synchronized(lock) {
                    if (!c.running) return@launch
                    event(c, buildJsonObject {
                        put("type", "delta"); put("context_id", c.id); put("message_id", id); put("no", no)
                        put("replace", n == 0); put("text", if (n == 0) text else part)
                    })
                }
            }
            synchronized(lock) {
                val m = add(c, "assistant", text)
                event(c, JsonObject(m + ("type" to JsonPrimitive("message")) + ("context_id" to JsonPrimitive(c.id))))
                c.running = false; state(c)
                if (c.name.isBlank()) c.name = prompt.take(40)
                row("reply", c.id, null, c.name, text, subscribed == c.id)
            }
        }
    }

    private fun finishRun(uuid: String) {
        scope.launch {
            delay(3_000)
            synchronized(lock) {
                val i = tasks.indexOfFirst { it["uuid"]?.jsonPrimitive?.content == uuid }
                if (i < 0) return@launch
                val result = "Demo result of “${tasks[i]["name"]!!.jsonPrimitive.content}”: all is well."
                tasks[i] = JsonObject(tasks[i] + mapOf("state" to JsonPrimitive("idle"), "last_run" to JsonPrimitive(now()),
                    "last_result" to JsonPrimitive(result), "last_result_preview" to JsonPrimitive(result)))
                row("task_result", null, uuid, tasks[i]["name"]!!.jsonPrimitive.content, result, false)
            }
        }
    }

    private fun state(c: Chat) = event(c, buildJsonObject {
        put("type", "state"); put("context_id", c.id); put("running", c.running); put("paused", c.paused)
        put("log_guid", c.guid); put("log_version", c.version)
    })

    private fun event(c: Chat, data: JsonObject) {
        if (subscribed != c.id) return
        listener?.onEvent("a0pocket", buildJsonObject { put("data", data) })
    }

    // ------------------------------------------------------------------ the socket

    private fun ack(data: JsonObject) = buildJsonObject {
        putJsonArray("results") { add(buildJsonObject { put("ok", true); put("data", data) }) }
    }

    fun socket(l: LiveSocket.Listener): LiveSocket = object : LiveSocket {
        override fun connect() {
            synchronized(lock) { listener = l }
            l.onConnected()
        }

        override fun emit(name: String, data: JsonElement, ack: ((JsonElement?) -> Unit)?) {
            val answer = synchronized(lock) {
                when (name) {
                    "hello" -> buildJsonObject { put("ok", true); put("device_id", DEVICE); put("contract", PocketApi.CONTRACT) }
                    "subscribe" -> {
                        val id = data.jsonObject["context_id"]?.jsonPrimitive?.contentOrNull
                        if (chats.none { it.id == id }) buildJsonObject {
                            put("ok", false); putJsonObject("error") { put("code", "chat_not_found"); put("message", "This chat does not exist on the server.") }
                        } else { subscribed = id; buildJsonObject { put("ok", true); put("context_id", id) } }
                    }
                    "unsubscribe" -> { subscribed = null; buildJsonObject { put("ok", true) } }
                    else -> null
                }
            }
            ack?.invoke(answer?.let(::ack) ?: buildJsonObject { putJsonArray("results") {} })
        }

        override fun close() {
            synchronized(lock) { if (listener === l) { listener = null; subscribed = null } }
            l.onClosed("closed")
        }
    }

    /** The app's start in demo mode: the paired server is the demo, in memory only. */
    fun attach() {
        io.github.king0james0.a0pocket.live.PocketServer.url = URL
        io.github.king0james0.a0pocket.live.PocketServer.key = KEY
    }

    /** "Try the demo" on the first screen: no server, no network, no pairing. */
    fun enter() {
        ConfigManager.applyDemoDefaults()
        reset()
        attach()
        io.github.king0james0.a0pocket.live.Live.line.stop()
        io.github.king0james0.a0pocket.live.Live.line.onForeground()
    }

    init { reset() }
}
