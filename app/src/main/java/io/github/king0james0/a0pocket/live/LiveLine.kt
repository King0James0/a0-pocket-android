package io.github.king0james0.a0pocket.live

import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.inbox.InboxRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.TimeZone

/** The old ConnectionWatchdog's wait, kept (A2): 1, 2, 4, 8, 16, then 30 s; back to 1 s after a good contact. */
class Backoff(private val baseMs: Long = 1_000, private val maxMs: Long = 30_000) {
    private var attempts = 0
    fun next(): Long = minOf(baseMs shl minOf(attempts++, 20), maxMs)
    fun reset() { attempts = 0 }
}

sealed interface LineState {
    data object Off : LineState
    data object NotPaired : LineState
    data object Connecting : LineState
    data object Live : LineState
    /** The one calm state for a lost network or server: the next try comes in [retryInMs]. */
    data class Waiting(val retryInMs: Long, val reason: String) : LineState
}

/**
 * Option C's connection layer (A2): a live line ONLY while the app is on screen. [onForeground] reads
 * the what-is-new list FIRST, then opens the socket; [onBackground] drops the line after [dropAfterMs].
 */
class LiveLine(
    private val scope: CoroutineScope,
    private val api: () -> PocketApi?,
    private val key: () -> String?,
    private val inbox: InboxRepository,
    private val socket: (LiveSocket.Listener) -> LiveSocket,
    private val dropAfterMs: Long = 5_000,
    private val backoff: Backoff = Backoff(),
) {
    private val _state = MutableStateFlow<LineState>(LineState.Off)
    val state: StateFlow<LineState> = _state
    private val _events = MutableSharedFlow<JsonObject>(extraBufferCapacity = 64)
    /** The `data` of each `a0pocket` event for the chat subscribed to last (CONTRACT, the live socket). */
    val events: SharedFlow<JsonObject> = _events

    private var line: Job? = null
    private var drop: Job? = null
    private var current: LiveSocket? = null
    private var subscription: JsonObject? = null
    private val networkBack = Channel<Unit>(Channel.CONFLATED)
    /** N1: a reply the user waits for holds the line after the app left the screen (ReplyWaitService). */
    @Volatile var keep = false

    fun onForeground() {
        drop?.cancel()
        drop = null
        if (line?.isActive == true) return
        line = scope.launch { run() }
    }

    fun onBackground() {
        if (drop?.isActive == true) return
        drop = scope.launch {
            delay(dropAfterMs)
            if (!keep) stop()
        }
    }

    fun onNetworkAvailable() {
        networkBack.trySend(Unit)
    }

    /** [fromVersion] from chat_history, so nothing is lost or doubled; null = only what happens from now. */
    fun subscribe(contextId: String, logGuid: String?, fromVersion: Int?) {
        subscription = buildJsonObject {
            put("context_id", contextId)
            if (logGuid != null) put("log_guid", logGuid)
            if (fromVersion != null) put("from_version", fromVersion)
        }
        current?.takeIf { _state.value == LineState.Live }?.emit("subscribe", subscription!!)
    }

    /** The resume point moves with each `state` event, so a reconnect's `subscribe` asks only for what it missed. */
    fun advance(logVersion: Int) {
        val s = subscription ?: return
        subscription = JsonObject(s + ("from_version" to kotlinx.serialization.json.JsonPrimitive(logVersion)))
    }

    fun stop() {
        line?.cancel()
        line = null
        current?.close()
        current = null
        _state.value = LineState.Off
    }

    @OptIn(ExperimentalCoroutinesApi::class)                   // select's onTimeout
    private suspend fun run() {
        val a = api()
        val k = key()
        if (a == null || k == null) {
            _state.value = LineState.NotPaired
            return
        }
        runCatching { inbox.refresh(a) }                       // the what-is-new list FIRST (A2)
        runCatching { a.clientInfo(TimeZone.getDefault().id) }
        while (true) {
            _state.value = LineState.Connecting
            val ended = CompletableDeferred<String>()
            val s = socket(object : LiveSocket.Listener {
                override fun onConnected() = hello(k)
                override fun onEvent(name: String, data: JsonElement?) = event(name, data)
                override fun onClosed(reason: String) { ended.complete(reason) }
            })
            current = s
            // a socket that cannot start (socket.io throws on an address cleared by Disconnect meanwhile) is a failed try
            runCatching { s.connect() }.onFailure { ended.complete("refused: ${it.message}") }
            val reason = ended.await()
            current = null
            val wait = backoff.next()
            _state.value = LineState.Waiting(wait, reason)
            select {
                onTimeout(wait) {}
                networkBack.onReceive {}
            }
        }
    }

    private fun hello(k: String) {
        val s = current ?: return
        s.emit("hello", buildJsonObject { put("key", k); put("contract", PocketApi.CONTRACT) }) { ack ->
            if (ok(ack)) {
                backoff.reset()
                _state.value = LineState.Live
                subscription?.let { s.emit("subscribe", it) }
            } else {
                s.close()                                      // a refused hello waits and tries again, never hangs
            }
        }
    }

    private fun event(name: String, data: JsonElement?) {
        if (name != "a0pocket") return                         // Agent Zero's own events share the namespace
        val payload = runCatching { data?.jsonObject?.get("data")?.jsonObject }.getOrNull() ?: return
        if (payload["type"]?.jsonPrimitive?.content == "inbox") {            // no context_id: never dropped (CONTRACT 1.1)
            val unread = payload["unread"]?.jsonPrimitive?.intOrNull ?: return
            val newestId = payload["newest_id"]?.jsonPrimitive?.longOrNull ?: return
            val a = api() ?: return
            scope.launch { inbox.onPush(a, unread, newestId) }
            return
        }
        val want = subscription?.get("context_id")?.jsonPrimitive?.content
        if (payload["context_id"]?.jsonPrimitive?.content != want) return
        _events.tryEmit(payload)
    }

    /** Agent Zero wraps a handler's answer: `{"results": [{"ok": true, "data": {...}}]}`. */
    private fun ok(ack: JsonElement?): Boolean = runCatching {
        ack!!.jsonObject["results"]!!.jsonArray.any { r ->
            r.jsonObject["ok"]?.jsonPrimitive?.booleanOrNull == true &&
                r.jsonObject["data"]?.jsonObject?.get("ok")?.jsonPrimitive?.booleanOrNull == true
        }
    }.getOrDefault(false)
}
