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
import kotlinx.serialization.json.JsonNull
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
        var guid = UUID.randomUUID().toString()
        var pinned = false
        var archived = false
        var profile = "agent0"
        var preset: String? = null
        val messages = mutableListOf<JsonObject>()
        var version = 0
        var running = false
        var paused = false
        var last = created
        var project: String? = null
    }

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val chats = mutableListOf<Chat>()
    private val tasks = mutableListOf<JsonObject>()
    private val inbox = mutableListOf<JsonObject>()
    private val projects = mutableListOf<JsonObject>()          // B5a: Agent Zero's projects, made up
    private var nextRow = 1L
    private var listener: LiveSocket.Listener? = null
    private var subscribed: String? = null

    private fun now() = OffsetDateTime.now(ZoneId.systemDefault()).toString()
    private fun seconds() = System.currentTimeMillis() / 1000.0

    /** A fresh demo world: one project folder, three chats (two in the folder), three tasks, two what-is-new rows. */
    fun reset() = synchronized(lock) {
        chats.clear(); tasks.clear(); inbox.clear(); projects.clear(); nextRow = 1
        projects += project("garden", "Garden", "Beds, pots and watering", "#06d6a0")
        chat("Garden report").also {                                    // B4: the files a reply can name
            it.project = "garden"
            add(it, "user", "Write a short garden report with a photo.")
            add(it, "assistant", "The report: [garden-report.pdf](file://$FILES/garden-report.pdf)\n\n" +
                "![The tomato plant](img://$FILES/tomato.png)\n\nMy notes are in $FILES/notes.txt. Last year's log at " +
                "/root/garden-log.txt is outside the work folder. Watering tips: [the guide](https://example.org/watering). " +
                "Last week's plan: [plan](ftp://example.org/plan.txt)")
        }
        chat("Plan a weekend walk").also {
            add(it, "user", "Find an easy walk near the lake for Saturday.")
            add(it, "assistant", "The lake loop is 6 km and flat. Start before 10 to miss the heat. Bring water: there is no cafe on the way.")
        }
        chat("Tomato watering").also {
            it.project = "garden"
            add(it, "user", "How often should I water tomatoes in pots?")
            add(it, "assistant", "Every morning in hot weather, every second day when it is cool. Water the soil, not the leaves.")
        }
        tasks += task("demo-task-news", "Morning summary", "idle", "0", "8", "*", "Three short lines about the day.")
        tasks += task("demo-task-plants", "Plant check", "idle", "0", "18", "1,4", "The basil needs water.")
        tasks += task("demo-task-off", "Weekly report", "disabled", "0", "9", "1", "")
        row("task_result", null, "demo-task-news", "Morning summary", "Three short lines about the day.", true)
        row("alert", null, null, "Disk almost full", "The server's disk is 91% full.", false, "warning")
        alerted = false
        later(chats.first { it.name == "Plan a weekend walk" })
    }

    /** N8: 15 s after the demo starts, one chat works on its own for a while (as if asked on the web page), then has a new reply. */
    private fun later(c: Chat) {
        scope.launch {
            delay(15_000)
            synchronized(lock) {
                if (c !in chats || c.running) return@launch
                add(c, "user", "And if it rains on Saturday?")
                reply(c, "And if it rains on Saturday?", think = 12_000)
            }
        }
    }

    private fun chat(name: String): Chat = Chat("demo" + UUID.randomUUID().toString().take(8), name, now()).also { chats.add(0, it) }

    private fun project(name: String, title: String, description: String, color: String) = buildJsonObject {
        put("name", name); put("title", title); put("description", description); put("color", color)
    }

    private fun projectOf(name: String?) = projects.firstOrNull { it["name"]?.jsonPrimitive?.content == name }

    /** B5a: projects_list and project_create, as the plugin answers them (the name from the title, `_2` when taken). */
    private fun projectRoute(name: String, b: JsonObject): Pair<Int, JsonObject> = when (name) {
        "projects_list" -> ok { put("projects", JsonArray(projects.sortedBy { it["name"]!!.jsonPrimitive.content })) }
        "project_create" -> {
            val title = b["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val color = b["color"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title.isEmpty() || title.length > 200) refuse(400, "bad_request", "title must be text of 1 to 200 characters.")
            else if (color.isNotEmpty() && !Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?").matches(color))
                refuse(400, "bad_request", "color must be empty or a colour such as #3a86ff.")
            else {
                val base = title.lowercase().replace(Regex("[^a-z0-9\\s-]"), "_").replace(Regex("\\s+"), "_")
                    .replace(Regex("_{2,}"), "_").trim('-').trim('_').ifEmpty { "project" }
                var n = 2
                var free = base
                while (projectOf(free) != null) free = "${base}_${n++}"
                val p = project(free, title, b["description"]?.jsonPrimitive?.contentOrNull.orEmpty(), color)
                projects += p
                ok { put("project", p) }
            }
        }
        else -> noRoute(name)
    }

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

    private fun row(kind: String, contextId: String?, taskUuid: String?, title: String, preview: String, read: Boolean,
                    level: String? = null) {
        inbox.add(0, buildJsonObject {
            put("id", nextRow++); put("kind", kind); put("context_id", contextId); put("task_uuid", taskUuid)
            put("title", title); put("preview", preview.take(300)); put("created_at", seconds()); put("read", read)
            put("level", level)
        })
        pushInbox()
    }

    /** (1.1) The socket's `inbox` event: the unread count and the newest row's id. No context_id, never filtered. */
    private fun pushInbox() {
        listener?.onEvent("a0pocket", buildJsonObject {
            put("data", buildJsonObject {
                put("type", "inbox"); put("unread", unread())
                put("newest_id", inbox.maxOfOrNull { it["id"]!!.jsonPrimitive.int } ?: 0)
            })
        })
    }

    private var alerted = false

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
        val file = if (name == "files_get") DEMO_FILES[req.url.queryParameter("path")] else null
        if (file != null) return@Interceptor Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("demo")
            .body(java.util.Base64.getDecoder().decode(file.second).toResponseBody(file.first.toMediaType())).build()
        val (code, out) = synchronized(lock) { answer(name, { req.url.queryParameter(it) }, body) }
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("demo")
            .body(out.toString().toResponseBody("application/json".toMediaType())).build()
    }

    // B4: the made-up work folder the "Garden report" reply names; files_get serves these and refuses the rest
    private const val FILES = "/a0/usr/workdir"
    private val DEMO_FILES = mapOf(
        "$FILES/garden-report.pdf" to ("application/pdf" to "JVBERi0xLjQKJSBjcmVhdGVkIGJ5IFBpbGxvdyBQREYgZHJpdmVyCjQgMCBvYmo8PAovVHlwZSAvQ2F0YWxvZwovUGFnZXMgNSAwIFIKPj5lbmRvYmoKNSAwIG9iajw8Ci9UeXBlIC9QYWdlcwovQ291bnQgMQovS2lkcyBbIDIgMCBSIF0KPj5lbmRvYmoKMSAwIG9iajw8Ci9UeXBlIC9YT2JqZWN0Ci9TdWJ0eXBlIC9JbWFnZQovV2lkdGggNjEyCi9IZWlnaHQgMjIwCi9GaWx0ZXIgWyAvQ0NJVFRGYXhEZWNvZGUgXQovRGVjb2RlUGFybXMgWyA8PAovSyAtMQovQmxhY2tJczEgdHJ1ZQovQ29sdW1ucyA2MTIKL1Jvd3MgMjIwCj4+IF0KL0JpdHNQZXJDb21wb25lbnQgMQovQ29sb3JTcGFjZSAvRGV2aWNlR3JheQovTGVuZ3RoIDEzNDAKPj5zdHJlYW0KJqBtDU////////////5DJDLj8gyEfB5DIAiOYFf+G/8N/9kGccgeY+QZxyBwOQ0D/uRZkSCpmmQtCGihUEWhFgJkdMiTIkHmQYgJkcyJB6ELQiQEwQP8IPtMIMLp6hcIPT1CD0wg9f20bJxI5iXOjY2jZDRgsSOKbIaNk4lycSOKbJxLk0bG4kcQF/T1V09Ok3VPT1dU9N09f6V7uk2k/6TpXT6V06Tf/09V/v9b0/1T/9f6/6TaWPpa9evTaTf////gv//////F//5FR/F/xf//9f/4X+v6//9KYDP//Rwv8wGf8wGf/////oL////////6/////9LIWP20rX+1yFj/IWNJtL/Vtf/f/fbX9tb//0uv20rXXtev+rSbS/wk2v9q2trtq2v7a2tr/EJiv2KYl1Y9iXViv2KgikMVwfCYX4YTWzRdrYX7C4QYW+JAhxESCDkMsfIQcRILjiQ7iIkF3yY5DQOIaxEhoccREcRHtL/9tL4rw15DIBpHHH//////////8gaAjkDwLvkFUMgyOQPBhyGQDDkNN8hlOQJH8gpP///+I//kJxJysPZHiBk+IuErLgk5OCbmxAyeE3KgiYZyNy8JuVhG5G5WHsi8ScqDuVhNzOVhFwpyK5nKzKwi8gZJycE3LwliB5WEXCblR6Lt2azOi82CRdtF5ojz79F5sEi84hIvNvRecSP0rNZnRduIUSPPiR5ovD4kecSPNF22Cv0Xmi82CiR5ovOIXpN003t6TaTat7wih0tvSbpJvSSbpvpptJuqb6bSfpum0m94RQ6STe302k3XpN/pek2l4j96XpdJfpdf+k3VfWk/XWk3/elpfWl1//j//evj//t/+l///////r/j////5P/42Db+if8fHpR7f//////+39Rl//H//6MX+XDvp1Ri8uFy4Xy4X1///////06y4Uxf5cL//0F/4N/egv/br3X///////79Bf/////5J3df/yT+SfXJP3///////uv5J//yT/tpf/tpN53zxG9ft+3vt/1+2l/+2v/tpcb03/+35OPbS/tYNtK0tLqO1g7S7SirS2P9tL/+1/9tKDqO0rWD+0v9iv2DKd2KDFMVvsGU7hisMVhiuv2K//DEEU//sU74YpgynfwxX4iIiIiIiIiIiIiIjiIiIiIiCLjiIiIiIiIiIiI+3WlrhJngyQWYj//////kMkMD5A8G7kFlyBhwmZ8grTIZb5DLfIMPoF8ub///2xx//8nhHZb5oIrlYTczlYRcysQPKwi4geS4tycE3Lwm5UGv9F5ojz/iR4PiR5ovOJHmwUSPNF5sFou3fovOISI8/9tW/6fptJum+m0m/SbeEUOkk3St+gkvHxpvrS6+tL9Jv70useLHv//x////X/75cmT9g////+P/b+o9g/bRit////8uC//p1lwtv9BYN///////f4N/+///kn//JP/uv5J9//M/5otL9v/9v9tKN6b8m+ePStdL+0v7S+D+0vbSqO0vS+ZkDKdiu+EVn4Yr38MV2xT4YrYrxERERxERERERERERERH//H/////////////////4AIAIAAsAAAEDAAEAAABkAgAAAQEDAAEAAADcAAAAAgEDAAEAAAABAAAAAwEDAAEAAAAEAAAABgEDAAEAAAABAAAAEQEEAAEAAAAIAAAAFgEDAAEAAADcAAAAFwEEAAEAAAChBAAAGgEFAAEAAAA0BQAAGwEFAAEAAAA8BQAAHAEDAAEAAAABAAAAAAAAAEgAAAABAAAASAAAAAEAAAAKZW5kc3RyZWFtCmVuZG9iagoyIDAgb2JqPDwKL1Jlc291cmNlcyA8PAovUHJvY1NldCBbIC9QREYgL0ltYWdlQiBdCi9YT2JqZWN0IDw8Ci9pbWFnZSAxIDAgUgo+Pgo+PgovTWVkaWFCb3ggWyAwIDAgNjEyLjAgMjIwLjAgXQovQ29udGVudHMgMyAwIFIKL1R5cGUgL1BhZ2UKL1BhcmVudCA1IDAgUgo+PmVuZG9iagozIDAgb2JqPDwKL0xlbmd0aCA0Nwo+PnN0cmVhbQpxIDYxMi4wMDAwMDAgMCAwIDIyMC4wMDAwMDAgMCAwIGNtIC9pbWFnZSBEbyBRCgplbmRzdHJlYW0KZW5kb2JqCjYgMCBvYmo8PAovQ3JlYXRpb25EYXRlIChEOjIwMjYwMTAxMDAwMDAwWikKL01vZERhdGUgKEQ6MjAyNjAxMDEwMDAwMDBaKQo+PmVuZG9iagp4cmVmCjAgNwowMDAwMDAwMDAwIDY1NTM2IGYgCjAwMDAwMDAxNDQgMDAwMDAgbiAKMDAwMDAwMTcyNyAwMDAwMCBuIAowMDAwMDAxODg5IDAwMDAwIG4gCjAwMDAwMDAwNDAgMDAwMDAgbiAKMDAwMDAwMDA4NyAwMDAwMCBuIAowMDAwMDAxOTg0IDAwMDAwIG4gCnRyYWlsZXIKPDwKL1Jvb3QgNCAwIFIKL1NpemUgNwovSW5mbyA2IDAgUgo+PgpzdGFydHhyZWYKMjA2NgolJUVPRg=="),
        "$FILES/tomato.png" to ("image/png" to "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAABJElEQVR42u2avRHCMAyFZR0TsA49BwU9IzEKPQ0LZBdo6KihMEeLbP3Yxk9VCu5Jn56SC3LS7XmnkYNp8AAAAAAAgD8H2J72cKAdQG6/qwlwQDb9fibAAfHDx8kEOFDy7PcwAQ4UttnchJWh1mOzIyI6JMnP1svVJGky+U/8KZ3o+Kv6HOfLK1/oMbQA39I1ocHg5tUrdbh59Uo17qF6jSZ3Un21MvdTfZ0+d1V9RZaZXiVi2l+aaxoHIttflBGv00MAxM+PPC9GCAAAAAAAAOC6NSDnbQVGaBSA+CkSZpxphCJNkOea7CaOMaEoC0dukj30OXgbbq7M8Rt9W01uciphqMatTlasdIzPyOJbkAw/fC3C6OuUUk5ifvcnfHoMAACMHW9mWmyijlIWAgAAAABJRU5ErkJggg=="),
        "$FILES/notes.txt" to ("text/plain" to "VG9tYXRvZXM6IHdhdGVyIHRoZSBzb2lsLCBub3QgdGhlIGxlYXZlcy4KQmFzaWw6IHBpbmNoIHRoZSBmbG93ZXJzLgo="),
    )

    private fun ok(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
        200 to buildJsonObject { put("ok", true); block() }

    private fun refuse(status: Int, code: String, message: String) =
        status to buildJsonObject { put("ok", false); putJsonObject("error") { put("code", code); put("message", message) } }

    private fun chatJson(c: Chat) = buildJsonObject {
        put("id", c.id); put("name", c.name); put("created_at", c.created); put("last_message", c.last)
        put("running", c.running); put("paused", c.paused); put("log_guid", c.guid); put("log_version", c.version)
        put("made_by_phone", true); put("pinned", c.pinned); put("archived", c.archived)
        put("project", projectOf(c.project)?.let { p -> JsonObject(p - "description") } ?: JsonNull)
    }

    // (1.1) the chat menu: made-up profiles and presets; the token count grows with the chat's text
    private val PROFILES = listOf("agent0" to "Agent 0", "developer" to "Developer", "researcher" to "Researcher")
    private val PRESETS = listOf("Default", "Efficiency", "Max power")

    private fun infoJson(c: Chat) = buildJsonObject {
        put("ok", true); put("context_id", c.id); put("name", c.name); put("pinned", c.pinned); put("archived", c.archived)
        put("running", c.running)
        put("tokens", 2400 + c.messages.sumOf { it["content"]!!.jsonPrimitive.content.length } / 4)
        put("context_window", 128000); putJsonObject("unavailable") {}
        put("agent_profile", c.profile)
        putJsonArray("agent_profiles") { PROFILES.forEach { (n, l) -> add(buildJsonObject { put("name", n); put("label", l) }) } }
        putJsonObject("model_preset") {
            put("effective", c.preset ?: PRESETS[0]); put("chosen_here", c.preset != null); put("allowed", true)
            putJsonArray("names") { PRESETS.forEach { add(JsonPrimitive(it)) } }
        }
    }

    private fun update(c: Chat, b: JsonObject): Pair<Int, JsonObject> {
        val given = listOf("name", "pinned", "archived", "agent_profile", "model_preset").filter { it in b }
        if (given.size != 1) return refuse(400, "bad_request", "Send exactly one of: name, pinned, archived, agent_profile, model_preset.")
        val v = b[given[0]]!!
        when (given[0]) {
            "name" -> c.name = v.jsonPrimitive.content.trim().ifBlank { return refuse(400, "bad_request", "name must be text of 1 to 200 characters.") }
            "pinned" -> c.pinned = v.jsonPrimitive.content == "true"
            "archived" -> c.archived = v.jsonPrimitive.content == "true"
            "agent_profile" -> c.profile = v.jsonPrimitive.content.takeIf { p -> PROFILES.any { it.first == p } }
                ?: return refuse(404, "agent_zero_refused", "Agent profile '${v.jsonPrimitive.content}' not found")
            else -> c.preset = (v as? JsonPrimitive)?.contentOrNull
        }
        return 200 to infoJson(c)
    }

    /** Compact: the messages become one summary, and the chat's log starts again (as Agent Zero's does). */
    private fun compact(c: Chat, action: String?): Pair<Int, JsonObject> = when {
        action != "stats" && action != "compact" -> refuse(400, "bad_request", "action must be stats or compact.")
        c.running -> refuse(409, "agent_zero_refused", "Cannot compact while agent is running")
        c.messages.size < 2 -> refuse(400, "agent_zero_refused", "Not enough messages to compact")
        action == "stats" -> ok {
            putJsonObject("stats") {
                put("message_count", c.messages.size)
                put("token_count", infoJson(c)["tokens"]!!.jsonPrimitive.int); put("model_name", c.preset ?: PRESETS[0])
            }
            put("started", false)
        }
        else -> {
            val n = c.messages.size
            c.messages.clear(); c.guid = UUID.randomUUID().toString(); c.version = 0
            add(c, "assistant", "Summary of the earlier $n messages: the demo chat so far, in short.")
            event(c, buildJsonObject { put("type", "reset"); put("context_id", c.id); put("log_guid", c.guid) })
            ok { put("stats", JsonNull); put("started", true) }
        }
    }

    private fun summary(t: JsonObject) = JsonObject(t - setOf("prompt", "system_prompt", "last_result"))

    private fun chatOf(id: String?) = chats.firstOrNull { it.id == id }
    private fun taskAt(id: String?) = tasks.indexOfFirst { it["uuid"]?.jsonPrimitive?.content == id }
    private val noChat = refuse(404, "chat_not_found", "This chat does not exist on the server.")
    private val noTask = refuse(404, "task_not_found", "No task has this id.")
    private fun noRoute(name: String) = refuse(404, "not_found", "Demo mode has no route $name.")

    /** One route of the contract, by its name; N7 (0.2.1): the chat, task and what-is-new routes each have their own function. */
    private fun answer(name: String, q: (String) -> String?, b: JsonObject): Pair<Int, JsonObject> = when {
        name.startsWith("chat") || name.startsWith("attachment") || name == "files_get" -> chatRoute(name, q, b)
        name.startsWith("task") -> taskRoute(name, q, b)
        name.startsWith("inbox") -> inboxRoute(name, q, b)
        name.startsWith("project") -> projectRoute(name, b)
        name == "health" -> ok { put("name", "a0 pocket plugin"); put("version", "demo"); put("contract", PocketApi.CONTRACT) }
        name == "session" -> ok {
            put("device_id", DEVICE); put("name", "Demo phone"); put("plugin", "demo")
            put("contract", PocketApi.CONTRACT); put("agent_zero", "demo")
        }
        name == "unpair" -> ok { put("device_id", DEVICE) }
        name == "client_info" -> ok { put("tz", b["tz"]?.jsonPrimitive?.contentOrNull ?: "") }
        else -> noRoute(name)
    }

    private fun chatRoute(name: String, q: (String) -> String?, b: JsonObject): Pair<Int, JsonObject> {
        fun s(k: String) = b[k]?.jsonPrimitive?.contentOrNull
        return when (name) {
            "chats_list" -> ok { put("chats", JsonArray(chats.map(::chatJson))) }
            "chat_create" -> s("project").let { p ->
                if (p != null && projectOf(p) == null) refuse(404, "project_not_found", "This project does not exist on the server.")
                else ok { put("chat", chatJson(chat("").also { it.project = p })) }
            }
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
            "chat_info" -> chatOf(q("context_id"))?.let { 200 to infoJson(it) } ?: noChat
            "chat_update" -> chatOf(s("context_id"))?.let { update(it, b) } ?: noChat
            "chat_compact" -> chatOf(s("context_id"))?.let { compact(it, s("action")) } ?: noChat
            "attachment_upload" -> chatOf(q("context_id"))?.let { c ->
                ok {
                    put("context_id", c.id); put("name", "demo_" + (q("filename") ?: "file")); put("size", 0)
                    put("sha256", "0".repeat(64))
                }
            } ?: noChat
            "attachment_get" -> refuse(404, "not_found", "Demo mode keeps no files.")
            "files_get" -> if (q("path").orEmpty().startsWith("$FILES/")) refuse(404, "not_found", "File no longer available on the server.")
                else refuse(403, "path_forbidden", "This file is outside the folders the phone may read.")
            else -> noRoute(name)
        }
    }

    private fun taskRoute(name: String, q: (String) -> String?, b: JsonObject): Pair<Int, JsonObject> {
        fun s(k: String) = b[k]?.jsonPrimitive?.contentOrNull
        return when (name) {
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
            else -> noRoute(name)
        }
    }

    private fun inboxRoute(name: String, q: (String) -> String?, b: JsonObject): Pair<Int, JsonObject> {
        return when (name) {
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
            else -> noRoute(name)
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

    private fun reply(c: Chat, prompt: String, think: Long = 0) {
        c.running = true; state(c)
        scope.launch {
            delay(think)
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
            }
            // 0.2.0: a reply makes no row. The demo's one alert comes a little after the first reply, to ring the bell.
            if (synchronized(lock) { !alerted.also { alerted = true } }) {
                delay(4_000)
                synchronized(lock) { row("alert", null, null, "Backup finished", "The nightly backup is done.", false, "success") }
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
                    "hello" -> {
                        scope.launch { delay(1_000); synchronized(lock) { pushInbox() } }   // as the plugin: ~1 s after hello
                        buildJsonObject { put("ok", true); put("device_id", DEVICE); put("contract", PocketApi.CONTRACT) }
                    }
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
