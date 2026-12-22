package io.github.king0james0.a0pocket.lite

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.IBinder
import android.os.Process
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.PocketChat
import io.github.king0james0.a0pocket.api.models.PocketHistory
import io.github.king0james0.a0pocket.api.models.PocketSent
import io.github.king0james0.a0pocket.chats.ChatBackend
import io.github.king0james0.a0pocket.chats.ChatStore
import io.github.king0james0.a0pocket.chats.PAGE
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.python.PythonRuntime
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset

/**
 * The app's side of A0 Lite: the `:a0lite` process ([A0LiteService]) and A0 Lite's own session socket, on which
 * pocket.py answers `{"type": "pocket"}` messages with the events of each turn. One chat runs at a time.
 */
object LiteLink {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private lateinit var app: Context
    private var binding: ServiceConnection? = null
    private var socket: LocalSocket? = null
    private var out: OutputStream? = null
    @Volatile var chat: String? = null
        private set
    @Volatile var running = false
        private set
    /** The open chat is a new one that got no message yet: the next new chat is this one. */
    @Volatile private var unused = false
    /** The open chat's process still has the model from before [use]: the next [open] starts a new one. */
    @Volatile private var stale = false
    private val _events = MutableSharedFlow<JsonObject>(extraBufferCapacity = 1024)
    val events: SharedFlow<JsonObject> = _events
    /** L8: the open chat's commands that wait for the user's Allow or Deny. */
    private val _asks = MutableStateFlow<List<LiteAsk>>(emptyList())
    val asks: StateFlow<List<LiteAsk>> = _asks
    /** L9: the open chat's tokens; null until a chat is open. */
    private val _usage = MutableStateFlow<LiteUsage?>(null)
    val usage: StateFlow<LiteUsage?> = _usage
    private val totals by lazy { app.getSharedPreferences("a0lite_usage", Context.MODE_PRIVATE) }
    private val errors = java.util.concurrent.ConcurrentHashMap<String, String>()

    private const val WAITS = "It keeps trying. Stop ends the turn."
    /** M3: the model refused the pictures; A0 Lite takes them out and asks again, so the reply still comes. */
    const val BLIND = "This model cannot see pictures. Pick a model that can, in Settings, Model for A0 Lite."

    /** E1: the last thing that went wrong in this chat. A new chat fails before its screen reads it, so the sentence is kept here. */
    fun error(chat: String): String? = errors[chat]

    fun init(context: Context) {
        app = context.applicationContext
        scope.launch { ConfigManager.commandModeFlow.drop(1).collect { runCatching { write(line("mode")) } } }
    }

    /** Opens the saved chat [want], or a new chat when it is null, and returns its id. */
    suspend fun open(want: String?): String = lock.withLock {
        chat?.let { if (!stale && socket != null && (want == it || want == null && unused)) return it }
        PythonRuntime.unavailableReason()?.let { throw PocketApiException(0, "no_python", it) }
        withContext(Dispatchers.IO) {
            end()
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {}
                override fun onServiceDisconnected(name: ComponentName?) {}
            }
            app.bindService(Intent(app, A0LiteService::class.java).putExtra(A0LiteService.EXTRA_CHAT, want), connection, Context.BIND_AUTO_CREATE)
            binding = connection
            val s = connect()
            val reader = s.inputStream.bufferedReader()
            val o = s.outputStream
            val hello = try {
                o.write(line("listen"))
                Json.parseToJsonElement(reader.readLine() ?: throw java.io.IOException("closed")).jsonObject
            } catch (e: java.io.IOException) {
                end()
                throw notStarted()
            }
            val missing = hello["missing"]?.jsonArray?.map { (it as JsonPrimitive).content }.orEmpty()
            if (missing.isNotEmpty()) {
                end()
                throw PocketApiException(0, "a0lite_hooks", "A0 Lite ${A0Lite.VERSION} does not have what the app uses: ${missing.joinToString()}.")
            }
            s.soTimeout = 0
            socket = s; out = o
            if (LiteModel.saved.value?.kind == LiteModel.Kind.CHATGPT) {    // L6: an access token lasts an hour; this process renews it
                try {
                    token()
                } catch (e: Exception) {
                    end()
                    throw PocketApiException(0, "chatgpt", ChatGpt.problem(e))
                }
                scope.launch { while (socket === s) { delay(5 * 60_000L); if (socket === s) runCatching { token() } } }
            }
            val id = (hello["chat"] as? JsonPrimitive)?.contentOrNull ?: throw notStarted()
            chat = id
            unused = want == null
            running = (hello["running"] as? JsonPrimitive)?.booleanOrNull == true
            _asks.value = (hello["asks"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { ask(it.jsonObject) }
            _usage.value = LiteUsage(id, null, false, totals.getLong(id, -1).takeIf { it >= 0 })
            scope.launch {
                runCatching {
                    reader.lineSequence().forEach { text ->
                        val e = Json.parseToJsonElement(text).jsonObject
                        follow(id, e)
                        _events.emit(e)
                    }
                }
                if (socket === s) {
                    running = false
                    _asks.value = emptyList()
                    _events.emit(buildJsonObject { put("event", "gone") })
                }
            }
            id
        }
    }

    /** X2: loads the phone model while the user still types; a running turn of another chat is left alone. */
    fun warm(want: String?) {
        if (ConfigManager.liteMode && LiteModel.saved.value?.kind == LiteModel.Kind.PHONE && !running) scope.launch { runCatching { LiteLink.open(want) } }
    }

    /** X2: the phone model holds up to 2 GB. Behind other apps it goes after [IDLE], but never under a running turn. */
    fun onBackground() {
        leaving?.cancel()
        if (LiteModel.saved.value?.kind != LiteModel.Kind.PHONE) return
        leaving = scope.launch {
            delay(IDLE)
            while (running) { delay(IDLE) }
            left = if (unused) null else chat
            restart()
        }
    }

    /** Back in front: the model loads again while the user reads. */
    fun onForeground() {
        leaving?.cancel()
        val id = left ?: return
        left = null
        warm(id)
    }

    private const val IDLE = 30_000L
    private var leaving: Job? = null
    private var left: String? = null

    /** M2: [parts] go to the model with the text (LiteMedia). */
    fun send(text: String, parts: List<LiteMedia.Part> = emptyList(), now: Boolean = false) {
        unused = false
        write(line(if (now) "now" else "send", text, parts))
    }

    fun stop() = write(line("stop"))

    private fun token() {
        val token = ChatGpt.access() ?: throw ChatGpt.Refused("You are not signed in to ChatGPT. Open Settings, then \"Model for A0 Lite\".")
        write((buildJsonObject { put("type", "pocket"); put("action", "token"); put("token", token) }.toString() + "\n").toByteArray())
    }

    /** L8: the user's answer to the command [id] waits for. */
    fun answer(id: Int, allow: Boolean) = write((buildJsonObject {
        put("type", "pocket"); put("action", "answer"); put("id", id); put("allow", allow)
    }.toString() + "\n").toByteArray())

    /** The state the events change: running, the waiting commands, and the tokens (summed per turn, kept per chat). */
    private fun follow(id: String, e: JsonObject) {
        when (e.str("event")) {
            "busy" -> {
                running = (e["running"] as? JsonPrimitive)?.booleanOrNull == true
                _usage.value = _usage.value?.let { if (running) it.copy(last = null, turned = false) else it.copy(turned = true) }
            }
            "ask" -> ask(e)?.let { a -> _asks.value = _asks.value + a }
            "asked" -> _asks.value = _asks.value.filter { it.id != (e["id"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
            "count" -> tokens(e["usage"] as? JsonObject)?.let { n ->
                val u = _usage.value ?: return@let
                val total = (u.total ?: 0) + n
                totals.edit().putLong(id, total).apply()
                _usage.value = u.copy(last = (u.last ?: 0) + n, turned = true, total = total)
            }
        }
    }

    private fun ask(e: JsonObject): LiteAsk? {
        val id = (e["id"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: return null
        return LiteAsk(id, e.str("command").orEmpty())
    }

    /** The tokens of one model request as the provider counted them; null when it sent no numbers. */
    internal fun tokens(usage: JsonObject?): Long? {
        fun n(k: String) = (usage?.get(k) as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        return n("total_tokens") ?: listOfNotNull(n("prompt_tokens"), n("completion_tokens")).takeIf { it.isNotEmpty() }?.sum()
    }

    /** Deletes a saved chat with all its files; an open one ends first. */
    suspend fun delete(id: String) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (id == chat) end()
            File(A0Lite.chats(app), id).deleteRecursively()
        }
    }

    /** L5: a new model or key holds from A0 Lite's next start, so the open chat's process ends now; the next message opens it again. */
    suspend fun restart() = lock.withLock { withContext(Dispatchers.IO) { end() } }

    /** U3: the chat [want] goes on with [choice] from its next message. A running turn keeps its model: false. */
    fun use(choice: LiteModel.Choice, want: String?): Boolean {
        if (running) return false
        LiteModel.save(choice)
        stale = true
        scope.launch {
            lock.withLock { if (stale) withContext(Dispatchers.IO) { end() } }      // a message sent meanwhile has started the new one
            warm(want)
        }
        return true
    }

    /** The saved chats, latest first. */
    fun chats(): List<PocketChat> = A0Lite.chats(app).listFiles().orEmpty().filter { File(it, "meta.json").isFile }.map { dir ->
        val meta = runCatching { Json.parseToJsonElement(File(dir, "meta.json").readText()).jsonObject }.getOrNull()
        val file = File(dir, "messages.jsonl")
        val first = A0Lite.messages(A0Lite.lines(dir)).firstOrNull { it.role == "user" }
            ?.let { it.content.ifEmpty { it.attachments.firstOrNull()?.substringAfterLast('/') } }.orEmpty()
        PocketChat(dir.name, name = (meta?.str("title") ?: first).lineSequence().firstOrNull().orEmpty().take(60),
            createdAt = meta?.str("created").orEmpty(),
            lastMessage = Instant.ofEpochMilli(maxOf(dir.lastModified(), file.lastModified())).atOffset(ZoneOffset.UTC).toString(),
            running = dir.name == chat && running)
    }.sortedByDescending { it.lastMessage }

    /** Waits for the session socket of the new process; A0 Lite makes it once its session has started. */
    private suspend fun connect(): LocalSocket {
        val began = System.currentTimeMillis()
        while (System.currentTimeMillis() - began < 120_000) {
            for (file in A0Lite.run(app).listFiles { f -> f.name.endsWith(".sock") }.orEmpty()) {
                val s = LocalSocket()
                try {
                    s.connect(LocalSocketAddress(file.path, LocalSocketAddress.Namespace.FILESYSTEM))
                    s.soTimeout = 30_000
                    return s
                } catch (e: java.io.IOException) {
                    s.close()
                }
            }
            if (System.currentTimeMillis() - began > 5_000 && pid() == null) break   // the process ended: Python failed
            delay(200)
        }
        end()
        throw notStarted()
    }

    /** The open chat's process ends: no other chat can start in it (A0LiteService). */
    private suspend fun end() {
        val s = socket
        socket = null; out = null; chat = null; running = false; stale = false     // first: the reader of a closed socket says "gone" while it is this one
        s?.let { runCatching { it.close() } }
        _asks.value = emptyList()
        binding?.let { runCatching { app.unbindService(it) } }
        binding = null
        pid()?.let { Process.killProcess(it) }
        for (i in 0 until 50) { if (pid() == null) break; delay(100) }
        A0Lite.run(app).listFiles { f -> f.name.endsWith(".sock") }?.forEach { it.delete() }
    }

    private fun pid(): Int? = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).runningAppProcesses
        ?.firstOrNull { it.processName == "${app.packageName}:a0lite" }?.pid

    @Synchronized
    private fun write(bytes: ByteArray) {
        val o = out ?: throw PocketApiException(0, "a0lite_closed", "A0 Lite is not running. Send the message again.")
        try {
            o.write(bytes); o.flush()
        } catch (e: java.io.IOException) {
            throw PocketApiException(0, "a0lite_closed", "A0 Lite is not running. Send the message again.")
        }
    }

    /** Each message carries the command mode, so a new `:a0lite` process starts with the user's mode (L8). */
    private fun line(action: String, text: String? = null, parts: List<LiteMedia.Part> = emptyList()) = (buildJsonObject {
        put("type", "pocket"); put("action", action); text?.let { put("text", it) }; put("mode", ConfigManager.commandMode.wire)
        if (parts.isNotEmpty()) putJsonArray("parts") { parts.forEach { addJsonObject { put("path", it.file.path); put("data", it.data.path); put("type", it.type) } } }
    }.toString() + "\n").toByteArray()

    private fun notStarted() = PocketApiException(0, "a0lite_start",
        if (LiteModel.saved.value?.kind == LiteModel.Kind.PHONE) PhoneModel.STOPPED else "A0 Lite did not start. The app's log has the reason.")
        .also { LogCollector.w("A0Lite", it.message) }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    /**
     * Passes the bridge's events to [store] in the shapes of the server's live socket (ChatStore.onEvent): the reply
     * streams into a bubble, "Thinking" and "Running a command" go to the working row, and the chat is read again from
     * `messages.jsonl` whenever a message is complete. Runs in [on] so the events keep their order.
     */
    fun relay(store: ChatStore, on: CoroutineScope) = on.launch {
        var live: Int? = null                              // the streaming reply's number, until the chat is read again
        events.collect { e ->
            val id = chat ?: return@collect
            fun event(type: String, vararg fields: Pair<String, Any>) = store.onEvent(buildJsonObject {
                put("context_id", id); put("type", type)
                fields.forEach { (k, v) -> if (v is Number) put(k, v) else if (v is Boolean) put(k, v) else put(k, v.toString()) }
            })
            fun note(sentence: String) { errors[id] = sentence; store.note(id, sentence); LogCollector.w("A0Lite", sentence) }
            val text = e.str("text").orEmpty()
            // a new turn clears the last sentence; the end of the wait for a model (its answer, or the turn's end) clears that one
            val starts = (e["running"] as? JsonPrimitive)?.booleanOrNull == true
            if (e.str("event") == "busy" && starts || e.str("event") in setOf("busy", "count") && errors[id]?.endsWith(WAITS) == true) errors.remove(id)
            when (e.str("event")) {
                "delta" -> {
                    val no = live ?: ((store.view(id).value.messages.filter { it.final }.maxOfOrNull { it.no } ?: 0) + 1).also { live = it }
                    event("delta", "no" to no, "text" to text, "message_id" to "live")
                }
                "state" -> if (text.isNotBlank()) event("activity", "heading" to text)
                "tool" -> event("activity", "heading" to A0LiteService.RUNNING)
                "busy" -> event("state", "running" to starts)
                "error" -> note(text)
                "waiting" -> if (LiteModel.saved.value?.kind != LiteModel.Kind.PHONE) note("A0 Lite cannot reach the model ($text). $WAITS")
                else {                                     // X2: the engine is gone; the next message starts a new one
                    scope.launch { restart(); event("state", "running" to false); note(PhoneModel.STOPPED) }
                }
                "blind" -> note(BLIND)
                "gone" -> { event("state", "running" to false); note("A0 Lite stopped. Send a message to start it again.") }
            }
            if (e.str("event") in setOf("state", "result", "say", "busy")) {
                live = null
                store.reload(id)
            }
        }
    }
}

/** The chat store's calls for A0 Lite's chats (ChatStore); the history is read from the chat's own files. */
object LiteBackend : ChatBackend {
    private lateinit var app: Context

    fun init(context: Context) { app = context.applicationContext }

    override suspend fun history(contextId: String, beforeNo: Int?): PocketHistory = withContext(Dispatchers.IO) {
        val dir = File(A0Lite.chats(app), contextId)
        // A0 Lite saves a new chat with its first message, a moment after the send that made it: the open chat is never gone
        if (!File(dir, "meta.json").isFile && LiteLink.chat != contextId) throw PocketApiException(404, "chat_not_found", "This chat is no longer on the phone.")
        val file = File(dir, "messages.jsonl")
        val all = A0Lite.messages(A0Lite.lines(dir), file.lastModified() / 1000.0)
        PocketHistory(true, contextId, all.filter { beforeNo == null || it.no < beforeNo }.takeLast(PAGE), "", 0,
            running = LiteLink.chat == contextId && LiteLink.running, paused = false, error = LiteLink.error(contextId))
    }

    /** M2: [attachments] are the files' paths from the work folder (LiteFiles.add); a picture also goes to the model as one. */
    override suspend fun send(contextId: String?, text: String, attachments: List<String>): PocketSent = say(contextId, text, attachments, now = false)

    /** "Send now" (James, 2026-12-22): the running turn stops and this message is answered at once. */
    override suspend fun intervene(contextId: String, text: String, attachments: List<String>): PocketSent = say(contextId, text, attachments, now = true)

    private suspend fun say(contextId: String?, text: String, attachments: List<String>, now: Boolean) = withContext(Dispatchers.IO) {
        val given = attachments.map { LiteMedia.given(app, File(A0Lite.work(app), it)) }
        val words = (listOf(text) + given.mapNotNull { it.words }).filter { it.isNotEmpty() }.joinToString("\n\n")
        val documents = attachments.zip(given).mapNotNull { (name, g) -> g.document?.let { name to it } }
        val id = LiteLink.open(contextId)
        LiteLink.send(LiteFiles.message(words, attachments, documents), given.flatMap { it.parts }, now)
        PocketSent(true, id, "", created = contextId == null)
    }

    override suspend fun pause(contextId: String, paused: Boolean) =
        throw PocketApiException(0, "not_supported", "A0 Lite cannot pause a turn. Stop ends it.")

    override suspend fun stop(contextId: String) {
        if (LiteLink.chat == contextId) LiteLink.stop()
    }
}

/** L8: a command of the agent that waits for the user's Allow or Deny. */
data class LiteAsk(val id: Int, val command: String)

/**
 * L9: [last] = the tokens of the last turn (all its model requests), [total] = the chat's, kept across restarts;
 * null = the provider sent no numbers. [turned] = a turn has ended or counted since the chat opened.
 */
data class LiteUsage(val chat: String, val last: Long?, val turned: Boolean, val total: Long?) {
    /** The line under the chat; null before there is anything to say. */
    fun line(): String? {
        val lastText = last?.let(::format) ?: if (turned) "not reported" else null
        val totalText = total?.let(::format) ?: if (turned) "not reported" else null
        if (lastText == null && totalText == null) return null
        return "Tokens: last reply ${lastText ?: "-"} · this chat ${totalText ?: "-"}"
    }

    private fun format(n: Long) = "%,d".format(java.util.Locale.US, n)
}
