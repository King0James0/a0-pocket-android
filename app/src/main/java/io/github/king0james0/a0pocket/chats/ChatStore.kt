package io.github.king0james0.a0pocket.chats

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.PocketHistory
import io.github.king0james0.a0pocket.api.models.PocketMessage
import io.github.king0james0.a0pocket.api.models.PocketSent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The chat calls the store makes (CONTRACT chat routes); PocketApi in the app, a fake in the tests. */
interface ChatBackend {
    suspend fun history(contextId: String, beforeNo: Int? = null): PocketHistory
    suspend fun send(contextId: String?, text: String, attachments: List<String>): PocketSent
    suspend fun intervene(contextId: String, text: String, attachments: List<String>): PocketSent
    suspend fun pause(contextId: String, paused: Boolean)
    suspend fun stop(contextId: String)
    /** The user took back a message whose [send] still waits (A0 Lite, LiteLink): that send ends with the code "dropped". */
    fun drop(contextId: String) {}
}

class ApiBackend(private val api: () -> PocketApi) : ChatBackend {
    override suspend fun history(contextId: String, beforeNo: Int?) = api().chatHistory(contextId, PAGE, beforeNo)
    override suspend fun send(contextId: String?, text: String, attachments: List<String>) = api().chatSend(contextId, text, attachments)
    override suspend fun intervene(contextId: String, text: String, attachments: List<String>) = api().chatIntervene(contextId, text, attachments)
    override suspend fun pause(contextId: String, paused: Boolean) { api().chatPause(contextId, paused) }
    override suspend fun stop(contextId: String) { api().chatStop(contextId) }
}

const val PAGE = 50

data class Bubble(
    val no: Int,
    val id: String,
    val role: String,
    val text: String,
    val timestamp: Double,
    val final: Boolean,
    val attachments: List<String> = emptyList(),
)

data class Queued(val key: Long, val text: String, val attachments: List<String> = emptyList())

data class ChatView(
    val contextId: String,
    val messages: List<Bubble> = emptyList(),      // sorted by `no`
    val running: Boolean = false,
    val paused: Boolean = false,
    val activity: List<String> = emptyList(),      // this turn's tool headings, oldest first
    val queue: List<Queued> = emptyList(),
    val logGuid: String? = null,
    val logVersion: Int? = null,
    val loaded: Boolean = false,
    val olderAvailable: Boolean = false,
    val gone: Boolean = false,
    val error: String? = null,
)

/**
 * The chat as the screen draws it: while the agent works, at most four times a second, the newest state each time. A reply
 * that grows comes piece by piece, and the whole reply was drawn again for each piece: a full core (James's phone, 2026-12-24).
 */
fun StateFlow<ChatView>.paced(): Flow<ChatView> = transform { emit(it); if (it.running) delay(250) }

/**
 * Every chat's state, kept PER CHAT (old bug B11: one shared "streaming" flag showed chat A's pause pill
 * on chat B). [subscribe] is LiveLine.subscribe; [advance] keeps the live line's resume point current.
 * The guards from the old app's fixed bugs are named where they apply.
 */
class ChatStore(
    private val backend: ChatBackend,
    private val scope: CoroutineScope,
    private val subscribe: (contextId: String, logGuid: String?, fromVersion: Int?) -> Unit,
    private val advance: (logVersion: Int) -> Unit = {},
) {
    private val chats = mutableMapOf<String, MutableStateFlow<ChatView>>()
    private val draining = mutableSetOf<String>()
    private var nextKey = 1L
    var openId: String? = null
        private set

    @Synchronized
    fun view(contextId: String): StateFlow<ChatView> = flow(contextId)

    @Synchronized
    private fun flow(id: String) = chats.getOrPut(id) { MutableStateFlow(ChatView(id)) }

    /** Opens a chat: the history first, then the live subscription from the history's version. */
    suspend fun open(contextId: String) {
        openId = contextId
        reload(contextId)
    }

    suspend fun reload(contextId: String) {
        val f = flow(contextId)
        val h = try {
            backend.history(contextId)
        } catch (e: PocketApiException) {
            f.update { it.copy(loaded = true, gone = e.code == "chat_not_found", error = e.message) }
            return                                        // B23: an unknown chat gets no live subscription
        }
        f.update {
            it.copy(messages = merge(emptyList(), h.messages.map(::bubble)), running = h.running, paused = h.paused,
                logGuid = h.logGuid, logVersion = h.logVersion, loaded = true, gone = false, error = h.error,
                olderAvailable = h.messages.size >= PAGE, activity = if (h.running) it.activity else emptyList())
        }
        if (openId == contextId) subscribe(contextId, h.logGuid, h.logVersion)
        drain(contextId)                                  // B19: the server's own `running` decides, not a stale pill
    }

    suspend fun older(contextId: String) {
        val f = flow(contextId)
        val first = f.value.messages.firstOrNull()?.no ?: return
        val h = runCatching { backend.history(contextId, beforeNo = first) }.getOrNull() ?: return
        f.update { it.copy(messages = merge(it.messages, h.messages.map(::bubble)), olderAvailable = h.messages.size >= PAGE) }
    }

    /** One `data` of the live socket (LiveLine.events). Only the open chat's events count (CONTRACT). */
    fun onEvent(e: JsonObject) {
        val id = e.str("context_id") ?: return
        if (id != openId) return
        val f = flow(id)
        when (e.str("type")) {
            "delta" -> f.update { v -> v.copy(messages = delta(v.messages, e)) }
            "message" -> {
                val m = runCatching { PocketApi.json.decodeFromJsonElement<PocketMessage>(e) }.getOrNull() ?: return
                f.update { v -> v.copy(messages = merge(v.messages, listOf(bubble(m)))) }
            }
            "activity" -> e.str("heading")?.let { h -> f.update { v -> v.copy(activity = (v.activity + h).takeLast(20)) } }
            "state" -> {
                val running = e["running"]?.jsonPrimitive?.booleanOrNull ?: return
                val version = e["log_version"]?.jsonPrimitive?.intOrNull
                f.update { v ->
                    v.copy(running = running, paused = e["paused"]?.jsonPrimitive?.booleanOrNull ?: v.paused,
                        logGuid = e.str("log_guid") ?: v.logGuid, logVersion = version ?: v.logVersion,
                        activity = if (running) v.activity else emptyList())
                }
                version?.let(advance)
                if (!running) scope.launch { drain(id) }
            }
            "reset" -> {
                f.update { v -> v.copy(messages = emptyList(), activity = emptyList(), logGuid = e.str("log_guid")) }
                scope.launch { reload(id) }
            }
            "chat_gone" -> f.update { v -> v.copy(gone = true, running = false, queue = emptyList()) }
        }
    }

    /**
     * Send. An idle chat gets a new turn now; a working chat keeps it in the queue for the next turn (the
     * app's own queue: CONTRACT chat_send). [steer] joins the running turn instead.
     */
    suspend fun send(contextId: String, text: String, attachments: List<String> = emptyList()) {
        val f = flow(contextId)
        val q = Queued(nextKey++, text, attachments)
        f.update { it.copy(queue = it.queue + q, error = null) }
        drain(contextId)
    }

    /** False after an error: the composer keeps the text. */
    suspend fun steer(contextId: String, text: String, attachments: List<String> = emptyList()): Boolean = try {
        backend.intervene(contextId, text, attachments)
        true
    } catch (e: PocketApiException) {
        flow(contextId).update { it.copy(error = e.message) }
        false
    }

    /** Shows an error on this chat (an upload that failed: the message is then not sent). */
    fun note(contextId: String, message: String?) = flow(contextId).update { it.copy(error = message) }

    fun unqueue(contextId: String, key: Long) {
        val f = flow(contextId)
        val sending = synchronized(this) { contextId in draining && f.value.queue.firstOrNull()?.key == key }
        f.update { v -> v.copy(queue = v.queue.filterNot { it.key == key }) }
        if (sending) backend.drop(contextId)
    }

    suspend fun pause(contextId: String, paused: Boolean) = act(contextId) {
        backend.pause(contextId, paused)
        flow(contextId).update { it.copy(paused = paused) }
    }

    suspend fun stop(contextId: String) = act(contextId) { backend.stop(contextId) }

    private suspend fun act(contextId: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: PocketApiException) {
            flow(contextId).update { it.copy(error = e.message) }
        }
    }

    /**
     * Sends the queue's head when the chat is idle. B10: the head leaves the queue only AFTER its send
     * succeeded, and the send runs NonCancellable, so a cut stream or a closed screen never drops it.
     */
    private suspend fun drain(contextId: String) {
        val f = flow(contextId)
        val head = synchronized(this) {
            val v = f.value
            if (v.running || v.paused || v.gone || v.queue.isEmpty() || contextId in draining) return
            draining += contextId
            v.queue.first()
        }
        try {
            withContext(NonCancellable) { backend.send(contextId, head.text, head.attachments) }
            f.update { v -> v.copy(queue = v.queue.filterNot { it.key == head.key }, running = true) }
        } catch (e: PocketApiException) {
            if (e.code == "dropped") scope.launch { drain(contextId) }         // the user took it back: the next one's turn
            else f.update { it.copy(error = e.message) }  // the message stays queued; a new send or state tries again
        } finally {
            synchronized(this) { draining -= contextId }
        }
    }

    companion object {
        fun bubble(m: PocketMessage) = Bubble(m.no, m.id, m.role, m.content, m.timestamp, m.isFinal, m.attachments)

        /** A message with a `no` the app already holds replaces it (CONTRACT, the live socket). */
        fun merge(old: List<Bubble>, new: List<Bubble>): List<Bubble> =
            (old.associateBy { it.no } + new.associateBy { it.no }).values.sortedBy { it.no }

        /** `replace: true` = the whole text so far; else `text` is the new part. A final bubble takes no delta. */
        fun delta(old: List<Bubble>, e: JsonObject): List<Bubble> {
            val no = e["no"]?.jsonPrimitive?.intOrNull ?: return old
            val text = e.str("text") ?: return old
            val replace = e["replace"]?.jsonPrimitive?.booleanOrNull == true
            val cur = old.firstOrNull { it.no == no }
            if (cur?.final == true) return old
            val next = cur?.copy(text = if (replace) text else cur.text + text)
                ?: Bubble(no, e.str("message_id").orEmpty(), "assistant", text, System.currentTimeMillis() / 1000.0, false)
            return merge(old, listOf(next))
        }

        private fun JsonObject.str(k: String) = runCatching { this[k]?.jsonPrimitive?.content }.getOrNull()
    }
}
