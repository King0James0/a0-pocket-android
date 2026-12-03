package io.github.king0james0.a0pocket.chat

import android.content.Context
import io.github.king0james0.a0pocket.api.MobileApiClient
import io.github.king0james0.a0pocket.api.models.ChatContext
import io.github.king0james0.a0pocket.api.models.ChatMessageDto
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * An in-session record of one tool invocation during the active assistant
 * turn. Not persisted: once the final event arrives or the turn is
 * abandoned, the list is cleared. Shown inline under the in-flight
 * assistant bubble as a compact timeline.
 */
data class ToolActivity(
    val id: String,
    val toolName: String,
    val startedAtMs: Long,
    val endedAtMs: Long? = null
) {
    val durationMs: Long? get() = endedAtMs?.let { it - startedAtMs }
    val inFlight: Boolean get() = endedAtMs == null
}

/**
 * A message the user typed while A0 was mid-turn. Held only on the phone
 * (no server-side queue). Drained by [ChatRepository.applyEvent] when the
 * current turn's `final` event arrives — the head item dispatches via
 * [ChatRepository.send] and the next assistant turn begins.
 */
data class QueuedMessage(
    val localId: String,
    val content: String,
    val attachments: List<String>,
    val queuedAtMs: Long,
)

/**
 * Data layer for chat. Owns the Room cache and the REST calls for send/history.
 * Does NOT own the NDJSON stream — that lives in A0PocketService and routes
 * events in via [applyEvent].
 */
class ChatRepository private constructor(
    private val db: ChatDatabase
) {

    companion object {
        const val DEFAULT_CONTEXT = "mobile-a0pocket"
        private const val CACHE_CAP_PER_CONTEXT = 500
        private const val TAG = "ChatRepository"

        @Volatile
        private var INSTANCE: ChatRepository? = null

        fun get(context: Context): ChatRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ChatRepository(
                    db = ChatDatabase.get(context.applicationContext)
                ).also { INSTANCE = it }
            }
        }
    }

    private val dao = db.chatMessageDao()

    // Per-context turn state. Previously these were singleton fields, which
    // leaked the streaming/paused/tool indicators across chats — opening a
    // new empty chat while another was mid-turn showed the pause pill in the
    // new chat (#2). Keeping them as maps keyed by contextId scopes them
    // correctly and lets the service decide whether ANY context is streaming
    // via the derived anyStreaming flow.
    private val _streamingByContext = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val _pausedByContext = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val _activeToolByContext = MutableStateFlow<Map<String, String?>>(emptyMap())
    private val _currentTurnToolsByContext =
        MutableStateFlow<Map<String, List<ToolActivity>>>(emptyMap())

    fun streaming(contextId: String): Flow<Boolean> =
        _streamingByContext.map { it[contextId] == true }

    fun paused(contextId: String): Flow<Boolean> =
        _pausedByContext.map { it[contextId] == true }

    fun activeTool(contextId: String): Flow<String?> =
        _activeToolByContext.map { it[contextId] }

    fun currentTurnTools(contextId: String): Flow<List<ToolActivity>> =
        _currentTurnToolsByContext.map { it[contextId] ?: emptyList() }

    /** True when at least one context has an assistant turn in flight. */
    val anyStreaming: Flow<Boolean> =
        _streamingByContext.map { m -> m.values.any { it } }

    private fun setStreaming(contextId: String, value: Boolean) {
        _streamingByContext.value = _streamingByContext.value.toMutableMap().also {
            if (value) it[contextId] = true else it.remove(contextId)
        }
    }

    private fun setPaused(contextId: String, value: Boolean) {
        _pausedByContext.value = _pausedByContext.value.toMutableMap().also {
            if (value) it[contextId] = true else it.remove(contextId)
        }
    }

    private fun setActiveTool(contextId: String, value: String?) {
        _activeToolByContext.value = _activeToolByContext.value.toMutableMap().also {
            if (value != null) it[contextId] = value else it.remove(contextId)
        }
    }

    private fun setCurrentTurnTools(contextId: String, value: List<ToolActivity>) {
        _currentTurnToolsByContext.value = _currentTurnToolsByContext.value.toMutableMap().also {
            if (value.isEmpty()) it.remove(contextId) else it[contextId] = value
        }
    }

    private val _remoteContexts = MutableStateFlow<List<ChatContext>>(emptyList())
    val remoteContexts: StateFlow<List<ChatContext>> = _remoteContexts.asStateFlow()

    private val _pendingQueueByContext = MutableStateFlow<Map<String, List<QueuedMessage>>>(emptyMap())

    fun pendingQueue(contextId: String): Flow<List<QueuedMessage>> =
        _pendingQueueByContext.map { it[contextId] ?: emptyList() }

    fun messages(contextId: String = DEFAULT_CONTEXT): Flow<List<ChatMessageEntity>> =
        dao.observe(contextId)

    suspend fun maxFinalMs(contextId: String = DEFAULT_CONTEXT): Long =
        dao.maxFinalCreatedAt(contextId) ?: 0L

    suspend fun refreshHistory(contextId: String = DEFAULT_CONTEXT, limit: Int = 50) {
        if (contextId.isBlank()) return
        MobileApiClient.chatHistory(contextId, limit = limit)
            .onSuccess { resp ->
                val rows = resp.messages.map { it.toEntity(contextId) }
                if (rows.isNotEmpty()) {
                    dao.upsertAll(rows)
                    dao.trim(contextId, CACHE_CAP_PER_CONTEXT)
                }
                // Reconcile turn state on stream re-open. If we still think a
                // turn is in flight but the latest persisted message is a
                // finalized assistant reply, the SSE `final` event arrived
                // while we were disconnected (e.g., user switched chats
                // mid-turn) and the subsequent replay-from-sinceMs filters
                // it out. Without this branch the pause/stop pill stays
                // stuck forever on the abandoned chat.
                val latest = rows.maxByOrNull { it.created_at_ms }
                val turnEnded = latest != null && latest.role == "assistant" && latest.is_final
                if (turnEnded && _streamingByContext.value[contextId] == true) {
                    setActiveTool(contextId, null)
                    setCurrentTurnTools(contextId, emptyList())
                    setPaused(contextId, false)
                    drainNextOrIdle(contextId)
                }
            }
            .onFailure { LogCollector.w(TAG, "refreshHistory failed: ${it.message}") }
    }

    suspend fun send(
        contextId: String = DEFAULT_CONTEXT,
        content: String,
        attachments: List<String> = emptyList()
    ): Result<String> {
        if (contextId.isBlank()) {
            return Result.failure(IllegalStateException("no chat selected"))
        }
        val trimmed = content.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) {
            return Result.failure(IllegalArgumentException("empty content"))
        }

        val result = MobileApiClient.chatSend(contextId, trimmed, attachments)
        result.onSuccess { resp ->
            // Optimistic inserts so the UI updates before the stream delivers the events.
            dao.upsert(
                ChatMessageEntity(
                    context_id = contextId,
                    id = resp.userMessageId,
                    role = "user",
                    content = trimmed,
                    created_at_ms = resp.createdAtMs,
                    is_final = true
                )
            )
            dao.upsert(
                ChatMessageEntity(
                    context_id = contextId,
                    id = resp.assistantMessageId,
                    role = "assistant",
                    content = "",
                    created_at_ms = resp.createdAtMs + 1,
                    is_final = false
                )
            )
            setStreaming(contextId, true)
        }
        return result.map { it.assistantMessageId }
    }

    /**
     * Queue a user message to dispatch after the current A0 turn finishes.
     * Returns the local id used to identify the queued bubble in the UI.
     * Streaming stays `true` so the composer keeps reflecting in-flight state.
     */
    fun enqueue(contextId: String, content: String, attachments: List<String>): String {
        val item = QueuedMessage(
            localId = "q-${UUID.randomUUID().toString().take(12)}",
            content = content,
            attachments = attachments,
            queuedAtMs = System.currentTimeMillis(),
        )
        _pendingQueueByContext.value = _pendingQueueByContext.value.toMutableMap().also { m ->
            m[contextId] = (m[contextId] ?: emptyList()) + item
        }
        setStreaming(contextId, true)
        return item.localId
    }

    /**
     * Drain the head queued message after the current A0 turn's `final`.
     * Peek-then-pop with NonCancellable so a stream collector cancellation
     * (context switch, pause/intervene) can't tear the send in half and
     * silently drop the queued message.
     */
    private suspend fun drainNextOrIdle(contextId: String) {
        val next = _pendingQueueByContext.value[contextId]?.firstOrNull()
        if (next == null) {
            setStreaming(contextId, false)
            return
        }
        withContext(NonCancellable) {
            val sent = send(contextId, next.content, next.attachments)
            if (sent.isSuccess) {
                popQueueHead(contextId)
            } else {
                LogCollector.w(TAG, "queue drain failed: ${sent.exceptionOrNull()?.message}")
                setStreaming(contextId, false)
            }
        }
    }

    private fun popQueueHead(contextId: String): QueuedMessage? {
        val list = _pendingQueueByContext.value[contextId].orEmpty()
        if (list.isEmpty()) return null
        val head = list.first()
        _pendingQueueByContext.value = _pendingQueueByContext.value.toMutableMap().also { m ->
            val rest = list.drop(1)
            if (rest.isEmpty()) m.remove(contextId) else m[contextId] = rest
        }
        return head
    }

    fun clearQueue(contextId: String) {
        _pendingQueueByContext.value = _pendingQueueByContext.value.toMutableMap().also { m ->
            m.remove(contextId)
        }
    }

    /**
     * Route an NDJSON event from the service's stream into Room.
     * No-op for unknown types (including `keepalive`).
     */
    suspend fun applyEvent(contextId: String, obj: JsonObject) {
        val type = obj["type"]?.jsonPrimitive?.content ?: return
        when (type) {
            "user_msg" -> {
                val id = obj["message_id"]?.jsonPrimitive?.content ?: return
                val content = obj["content"]?.jsonPrimitive?.content.orEmpty()
                val createdAt = obj["created_at_ms"]?.jsonPrimitive?.content?.toLongOrNull()
                    ?: System.currentTimeMillis()
                val attachments = parseAttachments(obj["attachments"] as? JsonArray)
                dao.upsert(
                    ChatMessageEntity(
                        context_id = contextId,
                        id = id,
                        role = "user",
                        content = content,
                        created_at_ms = createdAt,
                        is_final = true,
                        attachments_json = encodeAttachments(attachments)
                    )
                )
            }
            "delta" -> {
                val id = obj["message_id"]?.jsonPrimitive?.content ?: return
                val delta = obj["delta"]?.jsonPrimitive?.content.orEmpty()
                if (delta.isEmpty()) return
                val existing = dao.fetchOne(contextId, id)
                val newContent = (existing?.content ?: "") + delta
                val createdAt = existing?.created_at_ms ?: System.currentTimeMillis()
                dao.upsert(
                    ChatMessageEntity(
                        context_id = contextId,
                        id = id,
                        role = "assistant",
                        content = newContent,
                        created_at_ms = createdAt,
                        is_final = false
                    )
                )
                setStreaming(contextId, true)
            }
            "final" -> {
                val id = obj["message_id"]?.jsonPrimitive?.content ?: return
                val content = obj["content"]?.jsonPrimitive?.content.orEmpty()
                val createdAt = obj["created_at_ms"]?.jsonPrimitive?.content?.toLongOrNull()
                    ?: System.currentTimeMillis()
                dao.upsert(
                    ChatMessageEntity(
                        context_id = contextId,
                        id = id,
                        role = "assistant",
                        content = content,
                        created_at_ms = createdAt,
                        is_final = true
                    )
                )
                dao.trim(contextId, CACHE_CAP_PER_CONTEXT)
                setActiveTool(contextId, null)
                setCurrentTurnTools(contextId, emptyList())
                setPaused(contextId, false)
                drainNextOrIdle(contextId)
            }
            "paused" -> {
                val pausedVal = obj["paused"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                setPaused(contextId, pausedVal)
            }
            "stopped" -> {
                // Server kills the A0 task and publishes this. We clear
                // streaming + tools + paused, AND drop any queued messages
                // so the synthetic `final` that follows doesn't kick off
                // the next queued turn (stop = full halt).
                setActiveTool(contextId, null)
                setCurrentTurnTools(contextId, emptyList())
                setPaused(contextId, false)
                setStreaming(contextId, false)
                clearQueue(contextId)
            }
            "tool_call" -> {
                val toolName = obj["tool_name"]?.jsonPrimitive?.content ?: return
                val startedAt = obj["created_at_ms"]?.jsonPrimitive?.content?.toLongOrNull()
                    ?: System.currentTimeMillis()
                val updated = (_currentTurnToolsByContext.value[contextId] ?: emptyList()) +
                    ToolActivity(
                        id = UUID.randomUUID().toString(),
                        toolName = toolName,
                        startedAtMs = startedAt
                    )
                setCurrentTurnTools(contextId, updated)
                setActiveTool(contextId, toolName)
                setStreaming(contextId, true)
            }
            "tool_result" -> {
                val toolName = obj["tool_name"]?.jsonPrimitive?.content
                val endedAt = obj["created_at_ms"]?.jsonPrimitive?.content?.toLongOrNull()
                    ?: System.currentTimeMillis()
                val list = _currentTurnToolsByContext.value[contextId] ?: emptyList()
                val idx = list.indexOfLast {
                    it.endedAtMs == null && (toolName == null || it.toolName == toolName)
                }
                if (idx >= 0) {
                    val updated = list.toMutableList().also {
                        it[idx] = it[idx].copy(endedAtMs = endedAt)
                    }
                    setCurrentTurnTools(contextId, updated)
                }
                setActiveTool(contextId, null)
            }
        }
    }

    fun markStreamingIdle(contextId: String) {
        setStreaming(contextId, false)
        setActiveTool(contextId, null)
        setCurrentTurnTools(contextId, emptyList())
        setPaused(contextId, false)
    }

    /** Reset all per-context turn state. Called when the service is destroyed. */
    fun clearAllStreamingState() {
        _streamingByContext.value = emptyMap()
        _activeToolByContext.value = emptyMap()
        _currentTurnToolsByContext.value = emptyMap()
        _pausedByContext.value = emptyMap()
    }

    suspend fun refreshContexts(): Result<List<ChatContext>> {
        val result = MobileApiClient.chatContexts()
        result.onSuccess { _remoteContexts.value = it.contexts }
        return result.map { it.contexts }
    }

    suspend fun createContext(): Result<String> {
        val result = MobileApiClient.chatContextCreate()
        result.onSuccess {
            // Optimistically prepend to the list so the drawer updates immediately.
            val entry = ChatContext(
                id = it.id,
                displayName = it.displayName,
                lastMessageAtMs = it.createdAtMs
            )
            _remoteContexts.value = listOf(entry) + _remoteContexts.value.filterNot { c -> c.id == it.id }
        }
        return result.map { it.id }
    }

    suspend fun deleteContext(contextId: String): Result<Unit> {
        val result = MobileApiClient.chatContextDelete(contextId)
        result.onSuccess {
            _remoteContexts.value = _remoteContexts.value.filterNot { it.id == contextId }
            // Wipe the Room cache for that context so a later switch-back
            // doesn't show ghost rows.
            runCatching { dao.trim(contextId, 0) }
        }
        return result
    }

    private fun ChatMessageDto.toEntity(contextId: String) = ChatMessageEntity(
        context_id = contextId,
        id = id,
        role = role,
        content = content,
        created_at_ms = createdAtMs,
        is_final = isFinal,
        attachments_json = encodeAttachments(
            attachments.map {
                ChatAttachmentRef(path = it.path, filename = it.filename, mime = it.mime, size = it.size)
            }
        ),
    )

    private fun parseAttachments(arr: JsonArray?): List<ChatAttachmentRef> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            // Legacy: bare path string. Modern: {path, filename, mime, size}.
            when (el) {
                is JsonObject -> {
                    val path = el["path"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val filename = el["filename"]?.jsonPrimitive?.content
                        ?: path.substringAfterLast('/')
                    val mime = el["mime"]?.jsonPrimitive?.content ?: guessMime(path)
                    val size = el["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    ChatAttachmentRef(path = path, filename = filename, mime = mime, size = size)
                }
                else -> {
                    val path = (el as? kotlinx.serialization.json.JsonPrimitive)?.content
                        ?: return@mapNotNull null
                    ChatAttachmentRef(
                        path = path,
                        filename = path.substringAfterLast('/'),
                        mime = guessMime(path),
                        size = 0L,
                    )
                }
            }
        }
    }

    private fun guessMime(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "m4a", "mp4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "pdf" -> "application/pdf"
            "txt", "md" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
