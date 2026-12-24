package io.github.king0james0.a0pocket.chats

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.king0james0.a0pocket.api.PocketApi
import io.github.king0james0.a0pocket.api.PocketApiException
import io.github.king0james0.a0pocket.api.models.ChatContext
import io.github.king0james0.a0pocket.api.models.PocketChat
import io.github.king0james0.a0pocket.api.models.PocketChatInfo
import io.github.king0james0.a0pocket.api.models.PocketCompacted
import io.github.king0james0.a0pocket.api.models.PocketProject
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteFiles
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.notices.Notices
import io.github.king0james0.a0pocket.notices.ReplyWaitService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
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

    fun api(): PocketApi {
        if (ConfigManager.liteMode) throw PocketApiException(0, "server_only", "This needs Agent Zero on a server. A0 Lite on the phone does not have it.")
        return serverApi()
    }

    /** The paired server whatever path is in use (L12): Settings reads and disconnects it from A0 Lite mode too. */
    fun serverApi(): PocketApi {
        return PocketApi(PocketServer.url ?: throw PocketApiException(0, "not_paired", "This phone is not paired yet."), { PocketServer.key }, http)
    }

    /** N1: the server's chats that got a message from this phone and whose reply the user has not seen on the screen yet. */
    val awaited: MutableMap<String, Long> = java.util.concurrent.ConcurrentHashMap()
    private fun await(id: String) { awaited[id] = System.currentTimeMillis() }

    /** A message for the server is on its way: its chat is not in [awaited] yet. */
    fun sendsNow() = !ConfigManager.liteMode && sending.isNotEmpty()

    /** N1: a reply is ready while the app is hidden. A message that waits behind it goes now, and its reply is the one to tell of. */
    suspend fun answered(context: Context, chat: PocketChat) {
        if (serverStore.view(chat.id).value.queue.isNotEmpty()) serverStore.reload(chat.id)
        if (chat.id !in awaited) Notices.answer(context, chat.id, chat.name.ifBlank { "New chat" }, lite = false)
    }

    private val server = ApiBackend(::api)
    private val serverStore = ChatStore(object : ChatBackend by server {
        override suspend fun history(contextId: String, beforeNo: Int?) =
            server.history(contextId, beforeNo).also { if (!it.running && shown()) awaited -= contextId }
        override suspend fun send(contextId: String?, text: String, attachments: List<String>) =
            server.send(contextId, text, attachments).also { await(it.contextId) }
        override suspend fun intervene(contextId: String, text: String, attachments: List<String>) =
            server.intervene(contextId, text, attachments).also { await(contextId) }
        override suspend fun stop(contextId: String) { awaited -= contextId; server.stop(contextId) }      // he knows that it ends
    }, scope,
        subscribe = { id, guid, version -> Live.line.subscribe(id, guid, version) },
        advance = { Live.line.advance(it) })
    private val liteStore = ChatStore(LiteBackend, scope, subscribe = { _, _, _ -> })

    /** L3: A0 Lite's chats in A0 Lite mode, else the server's; the screens are the same. */
    val store: ChatStore get() = if (ConfigManager.liteMode) liteStore else serverStore

    private val _chats = MutableStateFlow<List<PocketChat>>(emptyList())
    val chats: StateFlow<List<PocketChat>> = _chats
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    init {
        scope.launch {
            Live.line.events.collect { e ->
                fun has(key: String) = (e[key] as? JsonPrimitive)?.content
                if (has("type") == "state" && has("running") == "false") {
                    if (shown()) has("context_id")?.let { awaited -= it } else ReplyWaitService.ended.trySend(Unit)
                }
                serverStore.onEvent(e)
            }
        }
        LiteLink.relay(liteStore, scope)
        scope.launch { LiteLink.waits.drop(1).collect { if (ConfigManager.liteMode) refresh() } }      // the list says which chats wait
    }

    /** The app is on the screen, so an open chat's reply is seen there. */
    private fun shown() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    suspend fun refresh() {
        if (ConfigManager.liteMode) {
            _chats.value = withContext(Dispatchers.IO) { LiteLink.chats() }
            _error.value = null; _projects.value = null; _foldersOff.value = null
            return
        }
        runCatching { api().chatsList().chats }
            .onSuccess {
                ConfigManager.syncSeen(it.associate { c -> c.id to c.logVersion })     // N4: a chat new to the phone starts read
                _chats.value = it; _error.value = null
            }
            .onFailure { _error.value = it.message }
        refreshProjects()
    }

    /** The old drawer's rows (ui/chat/ChatDrawer.kt) from the new list; [openId] is the chat on the screen, if any. */
    fun drawerRows(chats: List<PocketChat>, seen: Map<String, Int> = emptyMap(), openId: String = ""): List<ChatContext> = chats.map {
        ChatContext(id = it.id, displayName = it.name.ifBlank { "New chat" }, lastMessageAtMs = millis(it.lastMessage),
            pinned = it.pinned, archived = it.archived,
            mark = MenuText.mark(it.running, it.paused, it.logVersion, seen[it.id], open = it.id == openId),
            project = it.project)
    }

    private val _projects = MutableStateFlow<List<PocketProject>?>(null)
    /** B5a: Agent Zero's projects for the folders, or null when there are no folders (see [foldersOff]). */
    val projects: StateFlow<List<PocketProject>?> = _projects
    private val _foldersOff = MutableStateFlow<String?>(null)
    /** B5a: the server's sentence when its folder view (`_sidebar_folders`) is off; the list is then plain. */
    val foldersOff: StateFlow<String?> = _foldersOff

    /**
     * An older plugin has no `projects_list`: no folders and no sentence, the plain list as before. A lost network
     * (status 0) keeps the folders it had, as the chat list keeps its rows.
     */
    private suspend fun refreshProjects() {
        runCatching { api().projectsList().projects }
            .onSuccess { _projects.value = it; _foldersOff.value = null }
            .onFailure {
                val e = it as? PocketApiException
                if (e?.status == 0) return@onFailure
                _projects.value = null
                _foldersOff.value = e?.takeIf { x -> x.code == "feature_unavailable" }?.message
            }
    }

    /** B5a: a new Agent Zero project (its title, description and colour); the error is the server's sentence. */
    suspend fun createProject(title: String, description: String, color: String): Result<PocketProject> =
        runCatching { api().projectCreate(title, description, color).project }.onSuccess { refresh() }

    /** B5a: "New chat" in a folder: the chat is made at once in that project, as Agent Zero's web page does. */
    suspend fun newChatIn(project: String): String? = try {
        api().chatCreate(project).chat.id.also { refresh() }
    } catch (e: PocketApiException) {
        _error.value = e.message
        null
    }

    /**
     * The first send of a New chat (B22: no chat exists on the server until this send). Text only: a
     * `chat_send` with no `context_id` makes the chat. With attachments a chat must exist first (CONTRACT),
     * so `chat_create` comes right before the uploads. Returns the chat's id, or null after an error.
     */
    suspend fun firstSend(context: Context, text: String, files: List<Picked>): String? = try {
        val id = if (ConfigManager.liteMode) {
            val names = upload(context, "", files)
            withContext(Dispatchers.IO) { LiteLink.create(text.ifEmpty { files.joinToString { it.name } }) }
                .also { made -> scope.launch { liteStore.send(made, text, names) } }       // it can wait: the chat opens now and shows it
        } else if (files.isEmpty()) {
            api().chatSend(null, text).contextId.also(::await)
        } else {
            val made = api().chatCreate().chat.id
            val names = upload(context, made, files, key = "")
            api().chatSend(made, text, names)
            made.also(::await)
        }
        refresh()                                      // no draft to clear: the text left it with the tap on Send (R9)
        id
    } catch (e: PocketApiException) {
        _error.value = e.message                       // B9: a failed create says so; nothing closes silently
        if (ConfigManager.getDraft("").isEmpty()) ConfigManager.setDraft("", text)         // the user may look at another chat by now
        null
    } finally {
        _uploads.value = _uploads.value - ""
    }

    /** (1.1) The open chat's menu and gauge; MenuText.error turns a failure into its sentence. */
    suspend fun info(contextId: String): Result<PocketChatInfo> = runCatching { api().chatInfo(contextId) }

    /** One change from the menu; the lists are read again so the title, pins and archive follow it. */
    suspend fun change(contextId: String, field: String, value: kotlinx.serialization.json.JsonElement): Result<PocketChatInfo> =
        runCatching { api().chatUpdate(contextId, field, value) }.onSuccess { refresh() }

    suspend fun compact(contextId: String, action: String): Result<PocketCompacted> =
        runCatching { api().chatCompact(contextId, action) }

    suspend fun delete(contextId: String): Boolean = try {
        if (ConfigManager.liteMode) {
            liteStore.view(contextId).value.queue.forEach { liteStore.unqueue(contextId, it.key) }     // a message that waits goes with its chat
            LiteLink.delete(contextId)
        } else api().chatDelete(contextId)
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
    /** One running upload: the file's name, the bytes sent, and its size. */
    data class Upload(val name: String, val sent: Long, val total: Long)

    private val _uploads = MutableStateFlow<Map<String, Upload>>(emptyMap())
    /** The running upload of each chat (key: its id, "" for a New chat), for the composer's bar. */
    val uploads: StateFlow<Map<String, Upload>> = _uploads
    const val WAITS = "Your last message still waits to start. Send this one after it."
    private val sending = java.util.concurrent.ConcurrentHashMap<String, Deferred<*>>()
    private val local = java.util.concurrent.ConcurrentHashMap<String, android.net.Uri>()

    /**
     * Runs [work] (the uploads and the send) in the app's own scope, once per chat at a time. Before, it ran in the
     * composer's scope: a rebuilt screen (MEASURED on James's phone, 10:34:23) cancelled the send while its uploads
     * went on, and each extra tap on Send started one more full upload (6 copies of a 365 MB video on the
     * server). A call while one runs gets null and starts nothing; a caller that goes away does not stop [work].
     */
    suspend fun <T : Any> sendOnce(key: String, work: suspend () -> T?): T? {
        val mine = scope.async(start = CoroutineStart.LAZY) {
            try { work() } finally { sending.remove(key); _uploads.value = _uploads.value - key }
        }
        if (sending.putIfAbsent(key, mine) != null) {
            mine.cancel()
            if (key in LiteLink.waits.value) store.note(key, WAITS)      // M1: this can take as long as another chat's turn
            return null
        }
        mine.start()
        return mine.await()
    }

    /**
     * The phone's own copy of an attachment it sent or played: no download for it. A camera recording or a voice note
     * moves into the download cache when it is sent; a picked file is played from where it is, while the app runs.
     */
    fun localCopy(context: Context, contextId: String, name: String): android.net.Uri? =
        if (ConfigManager.liteMode) null else downloaded(context, contextId, name).takeIf { it.length() > 0 }?.let(android.net.Uri::fromFile)
            ?: local["$contextId/$name"]

    suspend fun upload(context: Context, contextId: String, files: List<Picked>, key: String = contextId): List<String> = files.map { f ->
        val app = context.applicationContext
        if (ConfigManager.liteMode)                                       // M2: into A0 Lite's work folder, on this phone
            return@map LiteFiles.add(app, f) { got, total -> _uploads.value = _uploads.value + (key to Upload(f.name, got, total)) }
        val r = app.contentResolver
        val unreadable = PocketApiException(0, "bad_attachment", "This file cannot be read.")
        var copy: File? = null
        val size = withContext(Dispatchers.IO) {
            val told = runCatching { r.openAssetFileDescriptor(f.uri, "r")?.use { it.length } }.getOrNull() ?: -1L
            if (told >= 0) told else {
                val c = File(File(app.cacheDir, "uploads").apply { mkdirs() }, "${System.nanoTime()}.part")
                copy = c
                (r.openInputStream(f.uri) ?: throw unreadable).use { input -> c.outputStream().use { input.copyTo(it) } }
                c.length()
            }
        }
        try {
            if (size > PocketApi.MAX_UPLOAD)
                throw PocketApiException(413, "body_too_large", "${f.name} is larger than 500 MB, the most a file can be.")
            _uploads.value = _uploads.value + (key to Upload(f.name, 0, size))
            var told = 0L
            val name = api().attachmentUpload(contextId, f.name, size, sent = { s ->
                if (s - told >= 512 * 1024 || s == size) { told = s; _uploads.value = _uploads.value + (key to Upload(f.name, s, size)) }
            }) {
                copy?.inputStream() ?: r.openInputStream(f.uri) ?: throw java.io.FileNotFoundException(f.name)
            }.name
            withContext(Dispatchers.IO) {
                if (f.mime?.startsWith("video/") == true)                  // the still from the phone's own copy
                    VideoStill.save(app, contextId, name) { m -> copy?.let { m.setDataSource(it.path) } ?: m.setDataSource(app, f.uri) }
                val keep = downloaded(app, contextId, name)
                val path = f.uri.path
                when {
                    copy != null -> { keep.parentFile?.mkdirs(); if (copy!!.renameTo(keep)) copy = null }
                    f.uri.scheme == "file" && path != null && path.startsWith(app.cacheDir.path) ->
                        { keep.parentFile?.mkdirs(); File(path).renameTo(keep) }       // a recording: moved, not copied
                    else -> local["$contextId/$name"] = f.uri
                }
            }
            name
        } finally {
            copy?.delete()
        }
    }

    private val fetching = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private fun downloaded(context: Context, contextId: String, name: String) =
        File(context.cacheDir, "downloads/$contextId/${name.substringAfterLast('/')}")

    /** A video's first-frame picture ([VideoStill]), or null: the video itself is not downloaded for it. */
    suspend fun still(context: Context, contextId: String, name: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val full = if (ConfigManager.liteMode) liteFile(context, name) else downloaded(context, contextId, name)
            VideoStill.get(context, contextId, name, full, http) {
                api().attachmentRequest(contextId, name)
            }
        }.getOrNull()
    }

    /**
     * Fetches one attachment into the shared cache folder and returns the file (for a picture, a sound or Open).
     * The bytes go to a `.part` file that is renamed when complete, and a second fetch of the same file waits for
     * the first: before, a tap on Play during the video bubble's own fetch got the half-written file (MEASURED on
     * the emulator with a 282 MB video: the player's FileDataSourceException). In A0 Lite mode the phone's own file.
     */
    suspend fun fetch(context: Context, contextId: String, name: String,
                      progress: (got: Long, total: Long) -> Unit = { _, _ -> }): File =
        if (ConfigManager.liteMode) withContext(Dispatchers.IO) { liteFile(context, name) } else download(downloaded(context, contextId, name), { api().attachmentRequest(contextId, name) }, progress) { r ->
            if (r.code == 404) PocketApiException(404, "not_found", "This file is no longer on the server.")  // B17
            else PocketApiException(r.code, "http_${r.code}", "The server answered ${r.code}.")
        }

    /** P2, P3: a file on this phone that the open A0 Lite chat names; throws the sentence when it may not or cannot open. */
    fun liteFile(context: Context, path: String): File = LiteFiles.find(context, liteStore.openId, path)

    /**
     * B4: a file Agent Zero names in a reply, by its server path, through `files_get`; kept in the same cache. In A0 Lite
     * mode the phone's own file, with no server call.
     */
    suspend fun fetchServerFile(context: Context, path: String, progress: (got: Long, total: Long) -> Unit = { _, _ -> }): File =
        if (ConfigManager.liteMode) withContext(Dispatchers.IO) { liteFile(context, path) } else try {
            download(serverFile(context, path), { api().filesRequest(path) }, progress, ::refusal)
        } catch (e: java.io.IOException) {
            throw lost()
        }

    private val sizes = java.util.concurrent.ConcurrentHashMap<String, Result<Long>>()

    /**
     * B4: a server file's size for its row, before any download: the response's Content-Length, then the line is
     * closed. `files_get` has no size-only answer, so this costs Agent Zero one read of the file; the server's answer
     * is kept for the session (a refusal too, so a refused row asks once), a lost network is not.
     */
    suspend fun serverFileSize(context: Context, path: String): Result<Long> = withContext(Dispatchers.IO) {
        if (ConfigManager.liteMode) return@withContext runCatching { liteFile(context, path).length() }
        val have = serverFile(context, path)
        if (have.length() > 0) return@withContext Result.success(have.length())
        val key = "${PocketServer.url}|$path"
        sizes[key] ?: runCatching {
            http.newCall(api().filesRequest(path)).execute().use { r ->
                if (!r.isSuccessful) throw refusal(r)
                r.body!!.contentLength()
            }
        }.recoverCatching { throw if (it is PocketApiException) it else lost() }
            .also { if ((it.exceptionOrNull() as? PocketApiException)?.status != 0) sizes[key] = it }
    }

    private fun serverFile(context: Context, path: String): File {
        val folder = java.security.MessageDigest.getInstance("SHA-256").digest("${PocketServer.url}|$path".toByteArray())
            .take(8).joinToString("") { "%02x".format(it) }
        return File(context.cacheDir, "downloads/files/$folder/${io.github.king0james0.a0pocket.ui.chats.ServerLinks.name(path)}")
    }

    /** The route's own sentence (`{"ok": false, "error": {"message": ...}}`), or the status when it sent none. */
    private fun refusal(r: okhttp3.Response): PocketApiException {
        val error = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(r.body!!.string()).let { it as kotlinx.serialization.json.JsonObject }
                .let { it["error"] as kotlinx.serialization.json.JsonObject }
        }.getOrNull()
        fun s(k: String) = (error?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.content
        return PocketApiException(r.code, s("code") ?: "http_${r.code}", s("message") ?: "The server answered ${r.code}.")
    }

    private fun lost() = PocketApiException(0, "no_connection", "The server cannot be reached. Check the network.")

    private suspend fun download(file: File, request: () -> okhttp3.Request, progress: (got: Long, total: Long) -> Unit,
                                 failed: (okhttp3.Response) -> PocketApiException): File = withContext(Dispatchers.IO) {
        val dir = file.parentFile!!.apply { mkdirs() }
        fetching.getOrPut(file.path) { Mutex() }.withLock {
            if (!file.exists() || file.length() == 0L) {
                val part = File(dir, file.name + ".part")
                try {
                    http.newCall(request()).execute().use { r ->
                        if (!r.isSuccessful) throw failed(r)
                        val total = r.body!!.contentLength()
                        r.body!!.byteStream().use { input ->
                            part.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                var got = 0L
                                var told = -1L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    got += n
                                    if (got - told >= 512 * 1024) { progress(got, total); told = got }
                                }
                                progress(got, total)
                            }
                        }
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
