package io.github.king0james0.a0pocket.ui.chat

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.king0james0.a0pocket.api.MobileApiClient
import io.github.king0james0.a0pocket.api.models.ChatContext
import io.github.king0james0.a0pocket.chat.ChatMessageEntity
import io.github.king0james0.a0pocket.chat.ChatRepository
import io.github.king0james0.a0pocket.chat.PendingAttachment
import io.github.king0james0.a0pocket.chat.QueuedMessage
import io.github.king0james0.a0pocket.chat.ToolActivity
import io.github.king0james0.a0pocket.chat.VoiceRecorder
import io.github.king0james0.a0pocket.chat.decodeAttachments
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.util.LogCollector
import io.github.king0james0.a0pocket.util.ServiceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val repo: ChatRepository = ChatRepository.get(app)
    private val recorder = VoiceRecorder(app)
    private val uploadJobs = mutableMapOf<String, Job>()

    val activeContextId: StateFlow<String> = ConfigManager.activeChatContextFlow
    val composingNewChat: StateFlow<Boolean> = ConfigManager.composingNewChatFlow
    val contexts: StateFlow<List<ChatContext>> = repo.remoteContexts

    val messages: StateFlow<List<ChatMessage>> = activeContextId
        .flatMapLatest { ctx -> repo.messages(ctx) }
        .map { list -> list.map { it.toUi() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // All per-context — opening an empty new chat while another is mid-turn
    // no longer leaks streaming/paused/tool indicators (fixes #2).
    val streaming: StateFlow<Boolean> = activeContextId
        .flatMapLatest { ctx -> repo.streaming(ctx) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val activeTool: StateFlow<String?> = activeContextId
        .flatMapLatest { ctx -> repo.activeTool(ctx) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val currentTurnTools: StateFlow<List<ToolActivity>> = activeContextId
        .flatMapLatest { ctx -> repo.currentTurnTools(ctx) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val paused: StateFlow<Boolean> = activeContextId
        .flatMapLatest { ctx -> repo.paused(ctx) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val pendingQueue: StateFlow<List<QueuedMessage>> = activeContextId
        .flatMapLatest { ctx -> repo.pendingQueue(ctx) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _pendingAttachments = MutableStateFlow<List<PendingAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<PendingAttachment>> = _pendingAttachments.asStateFlow()

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    // Per-chat composer draft. Held in-memory by the VM (which survives
    // rotation) and mirrored to SharedPreferences on every edit so the
    // text also survives process death when Android kills the backgrounded
    // app. Swaps to the new chat's saved draft whenever activeContextId
    // changes — chat A's in-progress text stays in chat A.
    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    init {
        viewModelScope.launch { repo.refreshContexts() }
        viewModelScope.launch {
            activeContextId.collect { ctx ->
                _draft.value = ConfigManager.getDraft(ctx)
            }
        }
    }

    fun attach() = ServiceState.setChatAttached(true)
    fun detach() = ServiceState.setChatAttached(false)

    /**
     * Enter new-chat compose mode. No server context is created here — the
     * composer opens against a blank context and the real context is created
     * lazily on the first send (see [send]). Backing out without sending
     * leaves no empty phantom context behind. Wired to every "New chat"
     * affordance (drawer, Chats "+", no-chat-selected CTA).
     */
    fun createAndActivateChat() {
        ConfigManager.activeChatContext = ""
        ConfigManager.composingNewChat = true
    }

    /**
     * Update the draft text for the active chat. Mirrors the change to
     * SharedPreferences so the draft survives rotation and process death.
     */
    fun updateDraft(text: String) {
        _draft.value = text
        val ctx = activeContextId.value
        if (ctx.isNotBlank()) ConfigManager.setDraft(ctx, text)
    }

    private fun clearDraftForActive() {
        val ctx = activeContextId.value
        _draft.value = ""
        if (ctx.isNotBlank()) ConfigManager.clearDraft(ctx)
    }

    fun send(text: String) {
        val trimmed = text.trim()
        val ready = _pendingAttachments.value.filter { it.status == PendingAttachment.Status.READY }
        val paths = ready.mapNotNull { it.serverPath }
        if (trimmed.isEmpty() && paths.isEmpty()) return
        val ctx = activeContextId.value

        // Lazy new-chat creation: in compose mode there is no server context
        // yet. Create one now, switch to it, and send. On failure keep the
        // typed text so nothing is lost. Slash commands and queueing don't
        // apply to a brand-new chat (no turn in flight).
        if (ctx.isBlank()) {
            viewModelScope.launch {
                val newId = repo.createContext().getOrNull() ?: return@launch
                ConfigManager.activeChatContext = newId  // also clears compose mode
                val result = repo.send(newId, trimmed, paths)
                if (result.isSuccess) {
                    _draft.value = ""
                    consumeAttachments(ready)
                }
            }
            return
        }

        // Drop the saved draft now that this turn is committed. Applies to
        // every send path below (stop / insert / queue / network send) —
        // each consumes the typed text. Cleared up-front so a process kill
        // after dispatch can't restore an already-sent message.
        clearDraftForActive()

        // /stop slash command: abort the current A0 turn. No queueing, no
        // network send of the typed text — the text is consumed as a command.
        if (STOP_COMMAND.matches(trimmed)) {
            viewModelScope.launch { MobileApiClient.chatStop(ctx) }
            return
        }

        // Slash-command pre-parse. /insert <text> always goes to the server's
        // intervene endpoint regardless of streaming state; A0 picks it up
        // mid-turn via its existing intervention mechanism.
        val insertMatch = INSERT_PREFIX.find(trimmed)
        if (insertMatch != null) {
            val remainder = trimmed.substring(insertMatch.range.last + 1).trim()
            if (remainder.isEmpty() && paths.isEmpty()) return
            viewModelScope.launch {
                val result = MobileApiClient.chatIntervene(ctx, remainder, paths)
                if (result.isSuccess) consumeAttachments(ready)
            }
            return
        }

        if (streaming.value) {
            // A0 is mid-turn: hold the message on the phone and dispatch on
            // the next `final`. Attachments are consumed immediately (they
            // were already uploaded; their server paths travel with the
            // queued item).
            repo.enqueue(ctx, trimmed, paths)
            consumeAttachments(ready)
            return
        }

        viewModelScope.launch {
            val result = repo.send(ctx, trimmed, paths)
            if (result.isSuccess) consumeAttachments(ready)
        }
    }

    private fun consumeAttachments(ready: List<PendingAttachment>) {
        val consumedIds = ready.map { it.id }.toSet()
        _pendingAttachments.value =
            _pendingAttachments.value.filterNot { it.id in consumedIds }
        ready.mapNotNull { it.localCachePath }.forEach { path ->
            runCatching { File(path).delete() }
        }
    }

    /**
     * Toggle the current context's A0 pause state. Calls the server, which
     * sets `context.paused`. A0's agent loop blocks at the next iteration
     * boundary while paused. The phone learns the new state via the
     * `paused` stream event.
     */
    fun togglePause() {
        val ctx = activeContextId.value
        val target = !paused.value
        viewModelScope.launch { MobileApiClient.chatPause(ctx, target) }
    }

    /**
     * Abort the current A0 turn (long-press on the pause pill, or /stop).
     * The chat history survives; the running turn is killed and the phone
     * gets a `stopped` event followed by a synthetic `final`.
     */
    fun stopTurn() {
        val ctx = activeContextId.value
        viewModelScope.launch { MobileApiClient.chatStop(ctx) }
    }

    companion object {
        private val INSERT_PREFIX = Regex("^/insert\\b", RegexOption.IGNORE_CASE)
        private val STOP_COMMAND = Regex("^/stop\\s*$", RegexOption.IGNORE_CASE)
    }

    fun addAttachmentFromUri(uri: Uri) {
        val ctx = activeContextId.value
        val app = getApplication<Application>()
        val resolver = app.contentResolver
        val (displayName, size) = queryNameAndSize(uri)
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val pending = PendingAttachment(
            displayName = displayName,
            mime = mime,
            sizeBytes = size,
            localSource = uri,
        )
        _pendingAttachments.value = _pendingAttachments.value + pending
        startUpload(ctx, pending) {
            resolver.openInputStream(uri)
                ?: throw java.io.IOException("cannot open $uri")
        }
    }

    fun addAttachmentFromFile(file: File, mime: String, markAsLocalCache: Boolean) {
        val ctx = activeContextId.value
        val pending = PendingAttachment(
            displayName = file.name,
            mime = mime,
            sizeBytes = file.length(),
            localCachePath = if (markAsLocalCache) file.absolutePath else null,
            localSource = Uri.fromFile(file),
        )
        _pendingAttachments.value = _pendingAttachments.value + pending
        startUpload(ctx, pending) { file.inputStream() }
    }

    fun removeAttachment(id: String) {
        uploadJobs.remove(id)?.cancel()
        val toRemove = _pendingAttachments.value.firstOrNull { it.id == id }
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
        toRemove?.localCachePath?.let { runCatching { File(it).delete() } }
    }

    private fun startUpload(
        contextId: String,
        initial: PendingAttachment,
        streamProvider: () -> InputStream
    ) {
        val job = viewModelScope.launch(Dispatchers.IO) {
            val part = MobileApiClient.UploadPart(
                filename = initial.displayName,
                mime = initial.mime,
                size = initial.sizeBytes,
                streamProvider = streamProvider
            )
            val result = MobileApiClient.uploadAttachments(
                contextId = contextId,
                parts = listOf(part),
                onProgress = { sent, _ ->
                    updatePending(initial.id) { it.copy(bytesSent = sent) }
                }
            )
            result.onSuccess { resp ->
                val up = resp.attachments.firstOrNull()
                if (up == null) {
                    updatePending(initial.id) {
                        it.copy(
                            status = PendingAttachment.Status.FAILED,
                            errorMessage = "server returned no attachment"
                        )
                    }
                } else {
                    updatePending(initial.id) {
                        it.copy(
                            status = PendingAttachment.Status.READY,
                            serverPath = up.path,
                            sizeBytes = if (it.sizeBytes > 0) it.sizeBytes else up.size,
                            bytesSent = if (it.sizeBytes > 0) it.sizeBytes else up.size
                        )
                    }
                }
            }.onFailure { err ->
                LogCollector.w("ChatViewModel", "upload failed: ${err.message}")
                updatePending(initial.id) {
                    it.copy(
                        status = PendingAttachment.Status.FAILED,
                        errorMessage = err.message ?: "upload failed"
                    )
                }
            }
            uploadJobs.remove(initial.id)
        }
        uploadJobs[initial.id] = job
    }

    private fun updatePending(id: String, transform: (PendingAttachment) -> PendingAttachment) {
        _pendingAttachments.value = _pendingAttachments.value.map {
            if (it.id == id) transform(it) else it
        }
    }

    private fun queryNameAndSize(uri: Uri): Pair<String, Long> {
        val resolver = getApplication<Application>().contentResolver
        var name = uri.lastPathSegment ?: "file"
        var size = -1L
        runCatching {
            resolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    fun startRecording(): Boolean {
        if (_recording.value) return true
        recorder.start() ?: return false
        _recording.value = true
        return true
    }

    fun stopRecording() {
        if (!_recording.value) return
        val result = recorder.stop()
        _recording.value = false
        if (result != null) {
            val (file, _) = result
            addAttachmentFromFile(file, mime = "audio/mp4", markAsLocalCache = true)
        }
    }

    fun cancelRecording() {
        if (!_recording.value) return
        recorder.cancel()
        _recording.value = false
    }

    private var pendingCameraFile: File? = null
    private var pendingCameraMime: String = "image/jpeg"

    /**
     * Prepare a destination file + content URI for the system camera app.
     * Call this right before launching `TakePicture()` or `CaptureVideo()`.
     * The returned Uri is what the camera will write to; we keep the File
     * + mime internally so `onCameraCaptured` can stream it into the upload
     * pipeline with the right type.
     */
    fun prepareCameraCaptureUri(video: Boolean = false): Uri {
        val app = getApplication<Application>()
        val dir = File(app.cacheDir, "camera").apply { mkdirs() }
        val file = if (video) {
            File(dir, "VID_${System.currentTimeMillis()}.mp4")
        } else {
            File(dir, "IMG_${System.currentTimeMillis()}.jpg")
        }
        pendingCameraFile = file
        pendingCameraMime = if (video) "video/mp4" else "image/jpeg"
        return FileProvider.getUriForFile(
            app,
            "${app.packageName}.fileprovider",
            file
        )
    }

    fun onCameraCaptured(success: Boolean) {
        val file = pendingCameraFile
        val mime = pendingCameraMime
        pendingCameraFile = null
        if (!success || file == null || !file.exists() || file.length() == 0L) {
            runCatching { file?.delete() }
            return
        }
        addAttachmentFromFile(file, mime = mime, markAsLocalCache = true)
    }

    override fun onCleared() {
        super.onCleared()
        uploadJobs.values.forEach { it.cancel() }
        uploadJobs.clear()
        if (_recording.value) recorder.cancel()
    }

    private fun ChatMessageEntity.toUi() = ChatMessage(
        id = id,
        role = if (role == "user") ChatRole.USER else ChatRole.ASSISTANT,
        content = content,
        createdAtMs = created_at_ms,
        isFinal = is_final,
        attachments = decodeAttachments(attachments_json),
    )
}
