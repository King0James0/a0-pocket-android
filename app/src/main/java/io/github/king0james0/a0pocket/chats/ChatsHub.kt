package io.github.king0james0.a0pocket.chats

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.ChatContext
import io.github.king0james0.a0pocket.api.models.PocketChat
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.live.PocketServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.time.OffsetDateTime

/**
 * The chat screens' one source (A5, on the new contract): the chat list from `chats_list`, every chat's
 * state in [store], and the uploads. It replaces chat/ChatRepository for the screens.
 */
object ChatsHub {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = OkHttpClient.Builder().addInterceptor(io.github.king0james0.a0pocket.demo.DemoServer.interceptor).build()

    fun api(): PocketApi = PocketApi(PocketServer.url ?: throw PocketApiException(0, "not_paired", "This phone is not paired yet."),
        { PocketServer.key }, http)

    val store = ChatStore(ApiBackend(::api), scope,
        subscribe = { id, guid, version -> Live.line.subscribe(id, guid, version) },
        advance = { Live.line.advance(it) })

    private val _chats = MutableStateFlow<List<PocketChat>>(emptyList())
    val chats: StateFlow<List<PocketChat>> = _chats
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    init {
        scope.launch { Live.line.events.collect { store.onEvent(it) } }
    }

    suspend fun refresh() {
        runCatching { api().chatsList().chats }
            .onSuccess { _chats.value = it; _error.value = null }
            .onFailure { _error.value = it.message }
    }

    /** The old drawer's rows (ui/chat/ChatDrawer.kt) from the new list. */
    fun drawerRows(chats: List<PocketChat>): List<ChatContext> = chats.map {
        ChatContext(id = it.id, displayName = it.name.ifBlank { "New chat" }, lastMessageAtMs = millis(it.lastMessage))
    }

    /**
     * The first send of a New chat (B22: no chat exists on the server until this send). Text only: a
     * `chat_send` with no `context_id` makes the chat. With attachments a chat must exist first (CONTRACT),
     * so `chat_create` comes right before the uploads. Returns the chat's id, or null after an error.
     */
    suspend fun firstSend(context: Context, text: String, files: List<Picked>): String? = try {
        val id = if (files.isEmpty()) {
            api().chatSend(null, text).contextId
        } else {
            val made = api().chatCreate().chat.id
            val names = upload(context, made, files)
            api().chatSend(made, text, names)
            made
        }
        ConfigManager.clearDraft("")
        refresh()
        id
    } catch (e: PocketApiException) {
        _error.value = e.message                       // B9: a failed create says so; nothing closes silently
        null
    }

    suspend fun delete(contextId: String): Boolean = try {
        api().chatDelete(contextId)
        ConfigManager.clearDraft(contextId)            // B18: deleting the chat clears its draft
        refresh()
        true
    } catch (e: PocketApiException) {
        _error.value = e.message
        false
    }

    /**
     * Each file is streamed from where it is. A file whose size its app does not tell is copied to the cache
     * first, so the upload can send a Content-Length (the plugin refuses a body without one).
     */
    suspend fun upload(context: Context, contextId: String, files: List<Picked>): List<String> = files.map { f ->
        val r = context.contentResolver
        val unreadable = PocketApiException(0, "bad_attachment", "This file cannot be read.")
        var copy: File? = null
        val size = withContext(Dispatchers.IO) {
            val told = runCatching { r.openAssetFileDescriptor(f.uri, "r")?.use { it.length } }.getOrNull() ?: -1L
            if (told >= 0) told else {
                val c = File(File(context.cacheDir, "uploads").apply { mkdirs() }, "${System.nanoTime()}.part")
                copy = c
                (r.openInputStream(f.uri) ?: throw unreadable).use { input -> c.outputStream().use { input.copyTo(it) } }
                c.length()
            }
        }
        try {
            if (size > PocketApi.MAX_UPLOAD)
                throw PocketApiException(413, "body_too_large", "${f.name} is larger than 500 MB, the most a file can be.")
            api().attachmentUpload(contextId, f.name, size) {
                copy?.inputStream() ?: r.openInputStream(f.uri) ?: throw java.io.FileNotFoundException(f.name)
            }.name
        } finally {
            copy?.delete()
        }
    }

    private val fetching = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    /**
     * Fetches one attachment into the shared cache folder and returns the file (for a picture, a sound or Open).
     * The bytes go to a `.part` file that is renamed when complete, and a second fetch of the same file waits for
     * the first: before, a tap on Play during the video bubble's own fetch got the half-written file (MEASURED on
     * the emulator with a 282 MB video: the player's FileDataSourceException).
     */
    suspend fun fetch(context: Context, contextId: String, name: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "downloads/$contextId").apply { mkdirs() }
        val file = File(dir, name.substringAfterLast('/'))
        fetching.getOrPut(file.path) { Mutex() }.withLock {
            if (!file.exists() || file.length() == 0L) {
                val part = File(dir, file.name + ".part")
                try {
                    http.newCall(api().attachmentRequest(contextId, name)).execute().use { r ->
                        if (r.code == 404) throw PocketApiException(404, "not_found", "This file is no longer on the server.")  // B17
                        if (!r.isSuccessful) throw PocketApiException(r.code, "http_${r.code}", "The server answered ${r.code}.")
                        part.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                    }
                    if (!part.renameTo(file)) throw PocketApiException(0, "no_space", "This file cannot be saved on the phone.")
                } finally {
                    part.delete()
                }
            }
        }
        file
    }

    fun open(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(view, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun millis(iso: String): Long = runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrDefault(0L)
}

/** A file the user picked: its content URI and the name to upload it as. */
data class Picked(val uri: android.net.Uri, val name: String, val mime: String?)
