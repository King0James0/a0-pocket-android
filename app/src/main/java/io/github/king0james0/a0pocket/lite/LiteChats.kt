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
import io.github.king0james0.a0pocket.notices.Notices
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
import kotlinx.coroutines.flow.update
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
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The app's side of A0 Lite: its processes ([A0LiteService]) and A0 Lite's own session socket in each, on which
 * pocket.py answers `{"type": "pocket"}` messages with the events of each turn. One process holds one chat, so M1
 * (James, 2026-12-23: a chat stopped when he used another one) gives each chat that works a process of its own, up to
 * [SLOTS]. The phone's own model is too big to run twice: its chats go one after the other.
 */
object LiteLink {
    /** One running A0 Lite: the chat it holds and the way to it. */
    private class Session(val slot: Int, val binding: ServiceConnection, val socket: LocalSocket) {
        val out: OutputStream = socket.outputStream
        @Volatile var chat = ""
        @Volatile var phone = false                       // it runs the phone's own model
        @Volatile var running = false                     // as A0 Lite says it
        @Volatile var sent = 0L                           // a message is on its way in and A0 Lite has not said "busy" yet
        @Volatile var ended = 0L                          // when the last turn ended: A0 Lite still writes a moment longer
        @Volatile var unused = false                      // a new chat that got no message yet: the next new chat is this one
        @Volatile var stale = false                       // it has the model from before [use]: its next message needs a new process
        val working get() = running || System.currentTimeMillis() - sent < 30_000
        val busy get() = working || System.currentTimeMillis() - ended < 1_500
    }

    const val SLOTS = 3                                   // as many services as A0Lite.SERVICES and the manifest have
    const val PHONE_WAITS = "The model on this phone works on one chat at a time. This message starts when the other chat is done."
    const val STARTS = "Starting A0 Lite"
    const val ALL_WORK = "$SLOTS chats are working. This message starts when one of them is done."

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()                            // one start or end at a time
    private lateinit var app: Context
    private val sessions = CopyOnWriteArrayList<Session>()
    @Volatile private var latest: Session? = null         // the chat that was opened last stays open when its turn ends
    private var adopted = false

    /** The chat that was opened last, if it is still open. */
    val chat: String? get() = latest?.chat
    val running: Boolean get() = sessions.any { it.running }
    fun running(chat: String) = session(chat)?.running == true
    fun holds(chat: String) = session(chat) != null
    private fun session(chat: String) = sessions.firstOrNull { it.chat == chat }

    /** Every event has its chat's id as `chat`. */
    private val _events = MutableSharedFlow<JsonObject>(extraBufferCapacity = 1024)
    val events: SharedFlow<JsonObject> = _events
    /** L8: the commands that wait for the user's Allow or Deny, of all chats. */
    private val _asks = MutableStateFlow<List<LiteAsk>>(emptyList())
    val asks: StateFlow<List<LiteAsk>> = _asks
    /** L9: the tokens of each chat that was opened. */
    private val _usage = MutableStateFlow<Map<String, LiteUsage>>(emptyMap())
    val usage: StateFlow<Map<String, LiteUsage>> = _usage
    /** Chats whose message waits for a place or for A0 Lite's start, with the sentence that says so. */
    private val _waits = MutableStateFlow<Map<String, String>>(emptyMap())
    val waits: StateFlow<Map<String, String>> = _waits
    private val totals by lazy { app.getSharedPreferences("a0lite_usage", Context.MODE_PRIVATE) }
    private val errors = java.util.concurrent.ConcurrentHashMap<String, String>()

    private const val WAITS = "It keeps trying. Stop ends the turn."
    /** M3: the model refused the pictures; A0 Lite takes them out and asks again, so the reply still comes. */
    const val BLIND = "This model cannot see pictures. Pick a model that can, in Settings, Model for A0 Lite."

    /** E1: the last thing that went wrong in this chat. A new chat fails before its screen reads it, so the sentence is kept here. */
    fun error(chat: String): String? = errors[chat]

    fun init(context: Context) {
        app = context.applicationContext
        scope.launch { ConfigManager.commandModeFlow.drop(1).collect { sessions.forEach { s -> runCatching { write(s, line("mode")) } } } }
        scope.launch { lock.withLock { adopt() } }
    }

    private fun phoneChosen() = LiteModel.saved.value?.kind == LiteModel.Kind.PHONE

    /**
     * A new chat for a message that begins with [text]; returns its id. It is on the phone at once, as the empty chat A0
     * Lite itself writes (its extensions/chat.py `write`), and A0 Lite resumes it: so it is in the list while its message
     * waits for a place (James's phone, 2026-12-23: he could not find such a chat again). One that [warm] opened is used.
     */
    fun create(text: String): String {
        val ready = sessions.firstOrNull { it.unused && !it.stale }?.also { it.unused = false }
        val id = ready?.chat ?: (1..10).map { (('a'..'z') + ('0'..'9')).random() }.joinToString("")
        val dir = File(A0Lite.chats(app), id).apply { mkdirs() }
        File(dir, "inputs.json").writeText("[]")
        File(dir, "scrollback.jsonl").writeText("")
        File(dir, "meta.json").writeText(buildJsonObject {
            put("id", id); put("created", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
            put("cwd", A0Lite.work(app).canonicalPath); put("last", text.take(160))
        }.toString())
        return id
    }

    /**
     * Opens the saved chat [want], or a new chat when it is null, and returns its id. A chat that works is never ended
     * for it. [toSend]: a message follows at once, so without a free place this waits, and nothing may end the chat meanwhile.
     */
    suspend fun open(want: String?, toSend: Boolean = false): String {
        PythonRuntime.unavailableReason()?.let { throw PocketApiException(0, "no_python", it) }
        val key = want.orEmpty()
        try {
            while (true) {
                lock.withLock {
                    withContext(Dispatchers.IO) {
                        val s = opened(want) ?: run {
                            val why = full()
                            if (toSend) _waits.update { it + (key to (why ?: STARTS)) }
                            else if (why != null) throw PocketApiException(0, "no_place", why)      // no message waits: nothing to say, nothing to wait for
                            if (why == null) start(want) else null
                        }
                        s?.also { val before = latest; latest = it; before?.let(::rest); if (toSend) { it.sent = System.currentTimeMillis(); it.unused = false } }?.chat
                    }
                }?.let { return it }
                delay(300)
                if (dropped.remove(key)) throw PocketApiException(0, "dropped", "")
            }
        } finally {
            if (toSend) _waits.update { it - key }
        }
    }

    private val dropped = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** The user took back the message of [chat] that waits for a place. */
    fun drop(chat: String) { if (waiting(chat)) dropped += chat }

    private fun waiting(chat: String) = _waits.value[chat].let { it != null && it != STARTS }

    /** The session that has the chat already. One with the model from before a switch ends here, but not under a turn. */
    private suspend fun opened(want: String?): Session? {
        adopt()
        val s = sessions.firstOrNull { if (want == null) it.unused else it.chat == want } ?: return null
        if (!s.stale || s.working) return s
        end(s)
        return null
    }

    /** Null when there is a place for one more chat, else the sentence. Chats that do not work make room. */
    private suspend fun full(): String? {
        sessions.filter { !it.busy }.forEach { end(it) }
        return if (phoneChosen() && sessions.any { it.phone }) PHONE_WAITS else if (sessions.size >= SLOTS) ALL_WORK else null
    }

    private suspend fun start(want: String?): Session {
        val slot = (0 until SLOTS).first { n -> sessions.none { it.slot == n } }
        kill(slot)
        A0Lite.wanted(app, slot).apply { parentFile?.mkdirs() }.writeText(want.orEmpty())
        val binding = bind(slot)
        val began = System.currentTimeMillis()
        while (System.currentTimeMillis() - began < 120_000) {
            sockets().firstNotNullOfOrNull { connect(it)?.let { s -> if (slot(s) == slot) s else { s.close(); null } } }
                ?.let {
                    val s = attach(Session(slot, binding, it), new = want == null)
                    if (want == null || s.chat == want) return s
                    end(s)                                             // never a message into another chat
                    throw notStarted()
                }
            if (System.currentTimeMillis() - began > 5_000 && pid(slot) == null) break   // the process ended: Python failed
            delay(200)
        }
        runCatching { app.unbindService(binding) }
        kill(slot)
        throw notStarted()
    }

    /**
     * Android may end the app's own process while a turn runs on in A0 Lite's (L10). The app started again takes it over
     * with its chat; before M1 it ended it.
     */
    private suspend fun adopt() {
        if (adopted) return
        adopted = true
        for (file in sockets()) {
            val s = connect(file) ?: continue
            val slot = slot(s)
            if (slot == null) { s.close(); continue }
            runCatching { attach(Session(slot, bind(slot), s), new = false) }
                .onSuccess { if (it.running) _events.emit(busy(it.chat, true)) else rest(it) }
        }
    }

    private fun bind(slot: Int): ServiceConnection {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {}
            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        app.bindService(Intent(app, A0Lite.SERVICES[slot]), connection, Context.BIND_AUTO_CREATE)
        return connection
    }

    /** A0 Lite makes the socket of a session once it has started; one of an ended process refuses. */
    private fun sockets() = A0Lite.run(app).listFiles { f -> f.name.endsWith(".sock") }.orEmpty()

    private fun connect(file: File): LocalSocket? {
        val s = LocalSocket()
        return try {
            s.connect(LocalSocketAddress(file.path, LocalSocketAddress.Namespace.FILESYSTEM))
            s.soTimeout = 30_000
            s
        } catch (e: java.io.IOException) {
            s.close()
            null
        }
    }

    /** Which of the app's A0 Lite processes answers at this socket. */
    private fun slot(s: LocalSocket): Int? = runCatching { s.peerCredentials.pid }.getOrNull()?.let { p -> (0 until SLOTS).firstOrNull { pid(it) == p } }

    /** The first words with pocket.py, then its events for as long as the process lives. */
    private suspend fun attach(s: Session, new: Boolean): Session {
        sessions += s
        val reader = s.socket.inputStream.bufferedReader()
        val hello = try {
            s.out.write(line("listen"))
            Json.parseToJsonElement(reader.readLine() ?: throw java.io.IOException("closed")).jsonObject
        } catch (e: java.io.IOException) {
            end(s)
            throw notStarted()
        }
        val missing = hello["missing"]?.jsonArray?.map { (it as JsonPrimitive).content }.orEmpty()
        if (missing.isNotEmpty()) {
            end(s)
            throw PocketApiException(0, "a0lite_hooks", "A0 Lite ${A0Lite.VERSION} does not have what the app uses: ${missing.joinToString()}.")
        }
        s.socket.soTimeout = 0
        if (LiteModel.saved.value?.kind == LiteModel.Kind.CHATGPT) {    // L6: an access token lasts an hour; this process renews it
            try {
                token(s)
            } catch (e: Exception) {
                end(s)
                throw PocketApiException(0, "chatgpt", ChatGpt.problem(e))
            }
            scope.launch { while (s in sessions) { delay(5 * 60_000L); if (s in sessions) runCatching { token(s) } } }
        }
        val id = hello.str("chat") ?: run { end(s); throw notStarted() }
        s.chat = id
        s.phone = hello.bool("phone")
        s.unused = new
        s.running = hello.bool("running")
        _asks.update { all -> all.filter { it.chat != id } + (hello["asks"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { ask(id, it.jsonObject) } }
        _usage.update { it + (id to LiteUsage(id, null, false, totals.getLong(id, -1).takeIf { n -> n >= 0 })) }
        scope.launch {
            runCatching {
                reader.lineSequence().forEach { text ->
                    val e = JsonObject(Json.parseToJsonElement(text).jsonObject + ("chat" to JsonPrimitive(id)))
                    follow(s, e)
                    _events.emit(e)
                }
            }
            if (s in sessions) {                                       // nobody ended it: the process is gone by itself
                lock.withLock { end(s) }
                _events.emit(buildJsonObject { put("event", "gone"); put("chat", id) })
            }
        }
        return s
    }

    /** X2: loads the phone model while the user still types; a running turn of another chat is left alone. */
    fun warm(want: String?) {
        if (ConfigManager.liteMode && phoneChosen() && sessions.none { it.phone && it.busy }) scope.launch { runCatching { open(want) } }
    }

    /** X2: the phone model holds more than 2 GB. Behind other apps it goes after [IDLE], but never under a running turn. */
    fun onBackground() {
        leaving?.cancel()
        leaving = scope.launch {
            delay(IDLE)
            while (true) {
                val s = sessions.firstOrNull { it.phone } ?: return@launch
                if (!s.busy && s.chat !in _waits.value) {
                    left = if (s.unused) null else s.chat
                    lock.withLock { if (!s.busy) end(s) }
                    return@launch
                }
                delay(IDLE)
            }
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
    fun send(chat: String, text: String, parts: List<LiteMedia.Part> = emptyList(), now: Boolean = false) {
        val s = session(chat) ?: throw closed()
        write(s, line(if (now) "now" else "send", text, parts))
    }

    fun stop(chat: String) { session(chat)?.let { write(it, line("stop")) } }

    private fun token(s: Session) {
        val token = ChatGpt.access() ?: throw ChatGpt.Refused("You are not signed in to ChatGPT. Open Settings, then \"Model for A0 Lite\".")
        write(s, (buildJsonObject { put("type", "pocket"); put("action", "token"); put("token", token) }.toString() + "\n").toByteArray())
    }

    /** L8: the user's answer to a command that waits. */
    fun answer(ask: LiteAsk, allow: Boolean) = write(session(ask.chat) ?: throw closed(), (buildJsonObject {
        put("type", "pocket"); put("action", "answer"); put("id", ask.id); put("allow", allow)
    }.toString() + "\n").toByteArray())

    /** A chat that does no work and is not the last one opened ends in a moment, and its memory goes back to the phone. */
    private fun rest(s: Session) {
        if (s !== latest) scope.launch {
            delay(5_000)
            lock.withLock { if (!s.busy && s !== latest) end(s) }
        }
    }

    /** The state the events change: running, the waiting commands, and the tokens (summed per turn, kept per chat). */
    private fun follow(s: Session, e: JsonObject) {
        fun count(change: (LiteUsage) -> LiteUsage) = _usage.update { all -> all[s.chat]?.let { all + (s.chat to change(it)) } ?: all }
        when (e.str("event")) {
            "busy" -> {
                val now = e.bool("running")
                if (!now) s.ended = System.currentTimeMillis()
                s.running = now; s.sent = 0
                count { if (now) it.copy(last = null, turned = false) else it.copy(turned = true) }
                if (!now) rest(s)
            }
            "ask" -> ask(s.chat, e)?.let { a -> _asks.update { it + a } }                // G2: none after "Always allow"
            "asked" -> _asks.update { all -> all.filterNot { it.chat == s.chat && "${it.id}" == e.str("id") } }
            "count" -> tokens(e["usage"] as? JsonObject)?.let { n ->
                val total = (_usage.value[s.chat]?.total ?: 0) + n
                totals.edit().putLong(s.chat, total).apply()
                count { it.copy(last = (it.last ?: 0) + n, turned = true, total = total) }
            }
        }
    }

    /** The question of [e] for the user; null when it needs no answer of his: "Always allow" answers a picture's here. */
    private fun ask(chat: String, e: JsonObject): LiteAsk? {
        val ask = LiteAsk(chat, e.str("id")?.toIntOrNull() ?: return null, e.str("command").orEmpty(), e.str("bill").orEmpty(), e.bool("helper"))
        if (ask.bill.isEmpty() || LiteModel.pictures.value.always?.company != ask.bill) return ask
        scope.launch { runCatching { answer(ask, true) } }
        return null
    }

    /** The tokens of one model request as the provider counted them; null when it sent no numbers. */
    internal fun tokens(usage: JsonObject?): Long? {
        fun n(k: String) = (usage?.get(k) as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        return n("total_tokens") ?: listOfNotNull(n("prompt_tokens"), n("completion_tokens")).takeIf { it.isNotEmpty() }?.sum()
    }

    /** Deletes a saved chat with all its files; an open one ends first. */
    suspend fun delete(id: String) {
        drop(id)
        lock.withLock {
            withContext(Dispatchers.IO) {
                session(id)?.let { end(it) }
                File(A0Lite.chats(app), id).deleteRecursively()
            }
        }
    }

    /**
     * L5: a new model or key holds from A0 Lite's next start, so what does not work ends now, and the next message opens
     * it again. A chat that works goes on to the end of its turn with what it has; one that only tries again and again to
     * reach its model ends too, for the new setting is most often the repair.
     */
    suspend fun restart() {
        sessions.forEach { it.stale = true }
        lock.withLock {
            withContext(Dispatchers.IO) {
                sessions.filter { !it.working || errors[it.chat]?.endsWith(WAITS) == true }.forEach { val ran = it.running; end(it); if (ran) _events.emit(busy(it.chat, false)) }
            }
        }
    }

    private fun busy(chat: String, running: Boolean) = buildJsonObject { put("event", "busy"); put("running", running); put("chat", chat) }

    /** U3: the chat [want] goes on with [choice] from its next message. A running turn keeps its model: false. */
    fun use(choice: LiteModel.Choice, want: String?): Boolean {
        if (want != null && session(want)?.working == true) return false
        LiteModel.save(choice)
        sessions.forEach { it.stale = true }
        scope.launch {
            lock.withLock { sessions.filter { it.stale && !it.working }.forEach { end(it) } }
            warm(want)
        }
        return true
    }

    /** The saved chats, latest first. */
    fun chats(): List<PocketChat> = A0Lite.chats(app).listFiles().orEmpty().filter { File(it, "meta.json").isFile }.map { dir ->
        val meta = runCatching { Json.parseToJsonElement(File(dir, "meta.json").readText()).jsonObject }.getOrNull()
        val file = File(dir, "messages.jsonl")
        PocketChat(dir.name, name = (if (waiting(dir.name)) "Waiting: " else "") + A0Lite.title(dir),
            createdAt = meta?.str("created").orEmpty(),
            lastMessage = Instant.ofEpochMilli(maxOf(dir.lastModified(), file.lastModified())).atOffset(ZoneOffset.UTC).toString(),
            running = running(dir.name))
    }.sortedByDescending { it.lastMessage }

    /** The chat's process ends, with its Python and all it started. */
    private suspend fun end(s: Session) {
        if (!sessions.remove(s)) return                                 // first: the reader of a closed socket says "gone" while it is in the list
        if (latest === s) latest = null
        runCatching { s.socket.close() }
        _asks.update { all -> all.filter { it.chat != s.chat } }
        runCatching { app.unbindService(s.binding) }
        kill(s.slot)
        if (s.chat.isNotEmpty()) File(A0Lite.run(app), "${s.chat}.sock").delete()
    }

    private suspend fun kill(slot: Int) {
        pid(slot)?.let { Process.killProcess(it) }
        for (i in 0 until 50) { if (pid(slot) == null) break; delay(100) }
    }

    private fun pid(slot: Int): Int? = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).runningAppProcesses
        ?.firstOrNull { it.processName == app.packageName + A0Lite.process(slot) }?.pid

    private fun write(s: Session, bytes: ByteArray) = synchronized(s) {
        try {
            s.out.write(bytes); s.out.flush()
        } catch (e: java.io.IOException) {
            throw closed()
        }
    }

    private fun closed() = PocketApiException(0, "a0lite_closed", "A0 Lite is not running. Send the message again.")

    /** Each message carries the command mode, so a new process starts with the user's mode (L8). */
    private fun line(action: String, text: String? = null, parts: List<LiteMedia.Part> = emptyList()) = (buildJsonObject {
        put("type", "pocket"); put("action", action); text?.let { put("text", it) }; put("mode", ConfigManager.commandMode.wire)
        if (parts.isNotEmpty()) putJsonArray("parts") { parts.forEach { addJsonObject { put("path", it.file.path); put("data", it.data.path); put("type", it.type) } } }
    }.toString() + "\n").toByteArray()

    private fun notStarted() = PocketApiException(0, "a0lite_start",
        if (phoneChosen()) PhoneModel.STOPPED else "A0 Lite did not start. The app's log has the reason.")
        .also { LogCollector.w("A0Lite", it.message) }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true

    /**
     * Passes the bridge's events to [store] in the shapes of the server's live socket (ChatStore.onEvent): the reply
     * streams into a bubble, "Thinking" and "Running a command" go to the working row, and the chat is read again from
     * `messages.jsonl` whenever a message is complete. Runs in [on] so the events keep their order.
     */
    fun relay(store: ChatStore, on: CoroutineScope) = on.launch {
        val live = mutableMapOf<String, Pair<Int, StringBuilder>>()    // each chat's streaming reply, until the chat is read again
        events.collect { e ->
            val id = e.str("chat") ?: return@collect
            fun event(type: String, vararg fields: Pair<String, Any>) = store.onEvent(buildJsonObject {
                put("context_id", id); put("type", type)
                fields.forEach { (k, v) -> if (v is Number) put(k, v) else if (v is Boolean) put(k, v) else put(k, v.toString()) }
            })
            // N2: the process went away under a turn, so its service cannot say it
            fun lost() { if (store.view(id).value.running) Notices.answer(app, id, A0Lite.title(File(A0Lite.chats(app), id)), lite = true, failed = true) }
            fun note(sentence: String) { errors[id] = sentence; store.note(id, sentence); LogCollector.w("A0Lite", sentence) }
            val text = e.str("text").orEmpty()
            // a new turn clears the last sentence; the end of the wait for a model (its answer, or the turn's end) clears that one
            val starts = e.bool("running")
            if (e.str("event") == "busy" && starts || e.str("event") in setOf("busy", "count") && errors[id]?.endsWith(WAITS) == true) errors.remove(id)
            when (e.str("event")) {
                "delta" -> {                               // the whole reply so far: the chat may have been opened in the middle of it
                    val (no, said) = live.getOrPut(id) { ((store.view(id).value.messages.filter { it.final }.maxOfOrNull { it.no } ?: 0) + 1) to StringBuilder() }
                    event("delta", "no" to no, "text" to said.append(text), "message_id" to "live", "replace" to true)
                }
                "state" -> if (text.isNotBlank()) event("activity", "heading" to text)
                "tool" -> event("activity", "heading" to A0LiteService.RUNNING)
                "busy" -> event("state", "running" to starts)
                "error" -> note(text)
                "waiting" -> if (session(id)?.phone != true) note("A0 Lite cannot reach the model ($text). $WAITS")
                else {                                     // X2: the engine is gone; the next message starts a new one
                    lost()
                    scope.launch { lock.withLock { session(id)?.let { end(it) } }; event("state", "running" to false); note(PhoneModel.STOPPED) }
                }
                "blind" -> note(BLIND)
                "gone" -> { lost(); event("state", "running" to false); note("A0 Lite stopped. Send a message to start it again.") }
            }
            if (e.str("event") in setOf("state", "result", "say", "busy")) {
                live.remove(id)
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
        if (!File(dir, "meta.json").isFile && !LiteLink.holds(contextId)) throw PocketApiException(404, "chat_not_found", "This chat is no longer on the phone.")
        val file = File(dir, "messages.jsonl")
        val all = A0Lite.messages(A0Lite.lines(dir), file.lastModified() / 1000.0)
        PocketHistory(true, contextId, all.filter { beforeNo == null || it.no < beforeNo }.takeLast(PAGE), "", 0,
            running = LiteLink.running(contextId), paused = false, error = LiteLink.error(contextId))
    }

    /** M2: [attachments] are the files' paths from the work folder (LiteFiles.add); a picture also goes to the model as one. */
    override suspend fun send(contextId: String?, text: String, attachments: List<String>): PocketSent = say(contextId, text, attachments, now = false)

    /** "Send now" (James, 2026-12-22): the running turn stops and this message is answered at once. */
    override suspend fun intervene(contextId: String, text: String, attachments: List<String>): PocketSent = say(contextId, text, attachments, now = true)

    private suspend fun say(contextId: String?, text: String, attachments: List<String>, now: Boolean) = withContext(Dispatchers.IO) {
        val given = attachments.map { LiteMedia.given(app, File(A0Lite.work(app), it)) }
        val words = (listOf(text) + given.mapNotNull { it.words }).filter { it.isNotEmpty() }.joinToString("\n\n")
        val documents = attachments.zip(given).mapNotNull { (name, g) -> g.document?.let { name to it } }
        val id = LiteLink.open(contextId ?: LiteLink.create(text), toSend = true)
        LiteLink.send(id, LiteFiles.message(words, attachments, documents), given.flatMap { it.parts }, now)
        PocketSent(true, id, "", created = contextId == null)
    }

    override suspend fun pause(contextId: String, paused: Boolean) =
        throw PocketApiException(0, "not_supported", "A0 Lite cannot pause a turn. Stop ends it.")

    override suspend fun stop(contextId: String) = LiteLink.stop(contextId)

    override fun drop(contextId: String) = LiteLink.drop(contextId)
}

/**
 * L8: a command of the agent in [chat], or of a [helper] of it (E1), that waits for the user's Allow or Deny. G2: a
 * picture, when [bill] names who bills it.
 */
data class LiteAsk(val chat: String, val id: Int, val command: String, val bill: String = "", val helper: Boolean = false)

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
