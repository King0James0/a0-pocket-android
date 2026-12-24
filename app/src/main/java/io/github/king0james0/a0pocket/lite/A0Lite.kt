package io.github.king0james0.a0pocket.lite

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.system.Os
import io.github.king0james0.a0pocket.MainActivity
import io.github.king0james0.a0pocket.R
import io.github.king0james0.a0pocket.api.models.PocketMessage
import io.github.king0james0.a0pocket.notices.Notices
import io.github.king0james0.a0pocket.python.PythonRuntime
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.OutputStream
import kotlin.concurrent.thread

/**
 * A0 Lite (agent0ai/a0lite, pinned in app/build.gradle.kts) on the phone. It runs unedited; the app's ONE bridge
 * file, src/main/python-app/pocket.py, is copied into A0 Lite's own config root as an extension.
 */
object A0Lite {
    const val VERSION = "0.19.0"
    const val TEST_CA = PythonRuntime.TEST_CA
    /** M1: one service, in a process of its own, for each chat that works at the same time (AndroidManifest.xml). */
    val SERVICES = listOf(A0LiteService::class.java, A0LiteService2::class.java, A0LiteService3::class.java)
    fun process(slot: Int) = if (slot == 0) ":a0lite" else ":a0lite${slot + 1}"
    private val turnedOff = listOf("a0lite/update", "a0lite/codex", "a0lite/tips")   // self-update, ChatGPT sign-in, terminal tips
    /** The bridge; OpenAI's Responses API (P-1 = A); web search at OpenAI, Anthropic and Google (S1-S3); web pages (0.3.2). */
    private val extensions = listOf("pocket.py", "responses.py", "search.py", "claude.py", "gemini.py", "web.py", "browse.py", "short.py", "remember.py", "pictures.py",
        "helper.py", "faults.py")

    fun home(context: Context) = File(context.filesDir, "a0lite")       // A0LITE_HOME: chats, config, the session socket
    fun work(context: Context) = File(context.filesDir, "work")         // the folder the agent works in
    fun chats(context: Context) = File(home(context), "chats")
    fun run(context: Context) = File(home(context), "run")              // pocket.py moves A0 Lite's session folder here
    fun root(context: Context) = File(home(context), "config/.a0lite")  // A0 Lite's personal config root
    /**
     * The id of the chat that the service of [slot] opens, "" = a new one. A file, and not an extra of the bind Intent:
     * while a binding is left, Android gives a new process its first Intent again, with the chat from before (measured
     * on the rig, 2026-12-23: a new chat's message went into an old chat).
     */
    fun wanted(context: Context, slot: Int) = File(home(context), "slot$slot")

    /**
     * Before Python starts, in the process that runs A0 Lite: its folders, the app's extensions, the plugins it does
     * not use, and the model set on the setup page (L5), whose key goes only into this process's environment.
     */
    fun prepare(context: Context, python: File) {
        val root = root(context)
        File(root, "extensions").mkdirs()
        work(context).mkdirs()
        for (name in extensions) File(python, "app/$name").copyTo(File(root, "extensions/$name"), overwrite = true)
        val file = File(root, "config.json")
        var config = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrDefault(JsonObject(emptyMap()))
        if (LiteModel.saved.value == null) config = LiteModel.without(config)
        LiteModel.saved.value?.let { kept -> if (kept.kind == LiteModel.Kind.PHONE) PhoneModel.start(context, kept) else kept }?.let {
            if (it.kind == LiteModel.Kind.PHONE) Os.setenv("A0POCKET_PHONE_MODEL", "${PhoneModel.CONTEXT}", true)
            config = LiteModel.configure(config, it)
            val key = if (it.kind == LiteModel.Kind.CHATGPT) ChatGpt.account.value?.access.orEmpty() else it.key   // L6: the app renews it (LiteLink)
            Os.setenv(it.kind.variable, key, true)
            Os.setenv("A0POCKET_CERT", it.cert, true)                      // X1: pocket.py trusts it for 127.0.0.1 alone
        }
        LiteModel.picturesBy()?.let {                                              // G1: pictures.py offers its tool only with these
            Os.setenv("A0POCKET_PICTURES", "${it.kind.id} ${it.url}", true)
            Os.setenv("A0POCKET_PICTURE_KEY", it.key, true)                        // KEY in its name: never in the shell
        }
        val plugins = (config["plugins"] as? JsonObject).orEmpty() + turnedOff.associateWith { JsonPrimitive(false) }
        file.writeText(JsonObject(config + ("plugins" to JsonObject(plugins))).toString())
        Os.setenv("A0LITE_HOME", home(context).path, true)
        Os.setenv("HOME", context.filesDir.path, true)
        // R5: python3 and python in the shell run the app's own Python (liba0py.so, src/main/cpp/a0py.c)
        val lib = context.applicationInfo.nativeLibraryDir
        val bin = File(home(context), "bin").apply { mkdirs() }
        for (name in listOf("python3", "python")) File(bin, name).let {
            if (runCatching { Os.readlink(it.path) }.getOrNull() == "$lib/liba0py.so") return@let     // another chat may use it now
            it.delete(); Os.symlink("$lib/liba0py.so", it.path)
        }
        Os.setenv("PATH", "${bin.path}:${System.getenv("PATH")}", true)
        Os.setenv("PYTHONHOME", python.path, true)
        Os.setenv("LD_LIBRARY_PATH", lib, true)
    }

    /** A0 Lite's command line: a new chat, saved with its first message, or the saved chat [chat] where it stopped. */
    fun args(python: File, chat: String?): List<String> =
        listOf(File(python, "app/a0lite/__main__.py").path, "--isolated") + (chat?.let { listOf("resume", it) } ?: emptyList())

    private const val SUMMARY = "Summary of our conversation so far:"   // a0lite/prompts/compaction-summary.md
    private val OLDER = Regex("""messages\.(\d+)\.jsonl""")

    /** A0 Lite's own notes, which it puts behind the user's words (a0lite/extensions/agent.py CHANGED, GONE, `note`). */
    private val NOTE = Regex("""^(The <[^>]+> section of your system prompt (changed|no longer applies)|The user ran `|""" +
        SUMMARY + """|conversation was compacted mid-task: )""")

    /**
     * All messages of the saved chat in [dir]. When A0 Lite shortens a long chat, `messages.jsonl` begins again with a
     * summary and the messages so far go on in `messages.<n>.jsonl` (its agent.restart); a refused picture makes such a
     * copy too, of messages that all stay. So: from the newest file back, each that begins otherwise than the one after it.
     */
    fun lines(dir: File): List<String> {
        fun first(lines: List<String>) = lines.firstOrNull { "\"role\": \"user\"" in it }.orEmpty()
        val old = dir.listFiles().orEmpty().mapNotNull { f -> OLDER.matchEntire(f.name)?.let { it.groupValues[1].toInt() to f } }
            .sortedByDescending { it.first }.map { it.second }
        var all = File(dir, "messages.jsonl").takeIf { it.isFile }?.readLines().orEmpty()
        var begins = first(all)
        for (file in old) {
            if (SUMMARY !in begins) break
            val before = file.readLines()
            if (first(before) != begins) { all = before + all; begins = first(before) }
        }
        return all
    }

    /**
     * A saved chat's `messages.jsonl` as the chat screen's messages: the user's own words and the replies. R8 (James,
     * 2026-12-21: "user should only see results"): the commands the agent ran, what they printed, A0 Lite's notes and
     * the system prompt are not shown; Restricted mode's question still shows each command before it runs. A0 Lite
     * keeps no time per message: each gets [time], the seconds when the file was last written.
     *
     * Two results are shown (0.3.2): what the `remember` tool kept or removed (K1), as a [MEMORY] row, and a picture of
     * `make_picture` (G2), which goes with the agent's next words as one it looked at does. Each job for a `helper` (E1)
     * is a [HELPER] row, also while it works.
     *
     * A picture is A0 Lite's own pair of parts, `Image <path>:` and the picture (plugins/a0lite/image). Behind the user's
     * words it is the user's. Alone it is one the agent looked at, in a user message A0 Lite made: it goes with the
     * agent's next words, or in a bubble of its own while there are none.
     */
    fun messages(lines: List<String>, time: Double = 0.0): List<PocketMessage> {
        val rows = mutableListOf<Said>()
        val seen = mutableListOf<String>()                              // the agent's pictures that wait for its next words
        var called = emptyMap<String?, String?>()                       // the last answer's calls: id -> tool
        val helpers = mutableMapOf<String?, Int>()                      // the helpers that work: call id -> row
        for (line in lines) {
            val m = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
            val role = m.str("role")
            if (role == "tool") when (called[m.str("tool_call_id")]) {
                "remember" -> said(role, m["content"]).text.let {
                    if (it.startsWith(LiteMemory.SAVED) || it.startsWith(LiteMemory.REMOVED)) rows += Said(MEMORY, it, emptyList())
                }
                "make_picture" -> MADE.matchEntire(said(role, m["content"]).text)?.let { seen += it.groupValues[1] }
                "helper" -> helpers.remove(m.str("tool_call_id"))?.let { at ->
                    val failed = said(role, m["content"]).text.let { it.startsWith("The helper failed: ") || it.endsWith("[Interrupted by the user]") }
                    rows[at] = rows[at].copy(text = rows[at].text + if (failed) " · failed" else " · done")
                }
            }
            if (role != "user" && role != "assistant") continue
            if (role == "assistant") called = (m["tool_calls"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .associate { it.str("id") to (it["function"] as? JsonObject)?.str("name") }
            val said = said(role, m["content"])
            when {
                role == "user" && said.files.isNotEmpty() -> rows += said
                role == "user" && said.text.isBlank() -> seen += said.pictures
                role == "user" && said.text == UNSEEN -> rows += said.copy(role = "assistant")
                role == "user" -> rows += said
                said.text.isNotBlank() -> { rows += said.copy(pictures = seen.toList()); seen.clear() }
            }
            if (role == "assistant") for (call in (m["tool_calls"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }) {
                val function = (call["function"] as? JsonObject)?.takeIf { it.str("name") == "helper" } ?: continue
                val task = runCatching { Json.parseToJsonElement(function.str("arguments").orEmpty()).jsonObject.str("task") }.getOrNull().orEmpty()
                helpers[call.str("id")] = rows.size
                rows += Said(HELPER, "Helper: " + task.lineSequence().firstOrNull().orEmpty().let { if (it.length > 80) it.take(79) + "…" else it }, emptyList())
            }
        }
        if (seen.isNotEmpty()) rows += Said("assistant", "", seen)
        return rows.mapIndexed { i, r ->
            // a picture the user gave is in the message twice: as a file and as a picture (LiteFiles.message, pocket.py)
            val pictures = r.pictures.filter { p -> r.files.none { p.endsWith("/$it") } }
            PocketMessage(i + 1, "${i + 1}", r.role, r.text, time, true, r.files + pictures.distinct())
        }
    }

    /** The name of the saved chat in [dir]: A0 Lite's own title, else its first words, else what the app wrote at its start. */
    fun title(dir: File): String {
        val meta = runCatching { Json.parseToJsonElement(File(dir, "meta.json").readText()).jsonObject }.getOrNull()
        val first = messages(lines(dir)).firstOrNull { it.role == "user" }
            ?.let { it.content.ifEmpty { it.attachments.firstOrNull()?.substringAfterLast('/') } }.orEmpty()
        return (meta?.str("title") ?: first.ifEmpty { meta?.str("last").orEmpty() }).lineSequence().firstOrNull().orEmpty().take(60)
    }

    private data class Said(val role: String, val text: String, val pictures: List<String>, val files: List<String> = emptyList())

    /** What pictures.py says of a picture it saved. */
    private val MADE = Regex("The picture is saved as (.+)\\. The chat shows it\\.")
    private val PICTURE = Regex("^Image (.+):$")
    /** What A0 Lite puts in a picture's place when the model refused it (plugins/a0lite/image/extensions/refused.py). */
    private const val REFUSED = "[An image was here."
    const val UNSEEN = "The model could not see this picture."
    /** The role of a row that says what the memory kept or removed (LiteMemory). */
    const val MEMORY = "memory"
    /** The role of a row for a job that the agent gave to a helper (helper.py). */
    const val HELPER = "helper"

    private fun said(role: String, content: kotlinx.serialization.json.JsonElement?): Said {
        val parts = (content as? JsonArray)?.mapNotNull { it as? JsonObject } ?: listOf(JsonObject(mapOf("text" to (content ?: JsonPrimitive("")))))
        val pictures = mutableListOf<String>()
        val files = mutableListOf<String>()
        val words = mutableListOf<String>()
        parts.forEachIndexed { i, part ->
            val text = part.str("text") ?: return@forEachIndexed
            val next = parts.getOrNull(i + 1)
            val path = PICTURE.find(text)?.groupValues?.get(1)
                ?.takeIf { next?.str("type") == "image_url" || next?.str("text")?.startsWith(REFUSED) == true }
            if (path != null) pictures += path
            else if (text.startsWith(REFUSED)) words += UNSEEN
            else if (role == "user" && !NOTE.containsMatchIn(text)) LiteFiles.split(text).let { (own, given) -> words += own; files += given }
            else if (role != "user") words += text
        }
        return Said(role, words.filter { it.isNotEmpty() }.distinct().joinToString("\n"), pictures, files)
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
}

/**
 * Runs A0 Lite in a process of its own (`:a0lite`, AndroidManifest.xml): Python runs once per process and A0 Lite holds
 * one chat per process, so another chat gets another of [A0Lite.SERVICES] (LiteLink). Bound: it lives while the app holds
 * it. L10: while a turn runs it is also started and in the foreground (type specialUse), with a notification that says
 * what runs and has Stop, so Android does not freeze or end the turn in the background.
 */
open class A0LiteService : Service() {
    private val note by lazy { NOTIFICATION_ID + 100 * A0Lite.SERVICES.indexOf(javaClass) }
    private var started = false
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var watch: OutputStream? = null
    private val work by lazy { LiteWork(this) { tell("$it\n") } }    // W0: what a Python tool asks Android to do
    private var working = false                                      // main thread from here down
    private var shown = false
    private var since = 0L
    private var doing = "Thinking"

    override fun onBind(intent: Intent): IBinder {
        if (!started) {
            started = true
            val wanted = A0Lite.wanted(this, A0Lite.SERVICES.indexOf(javaClass))
            val chat = wanted.takeIf { it.isFile }?.readText()?.ifEmpty { null }
            thread(name = "a0lite") {
                val ended = runCatching {
                    val python = PythonRuntime.home(this)
                    PythonRuntime.run(this, A0Lite.args(python, chat), A0Lite.work(this)) { A0Lite.prepare(this, it) }
                }
                LogCollector.w("A0Lite", "A0 Lite ended: ${ended.getOrNull() ?: ended.exceptionOrNull()?.message}")
                Process.killProcess(Process.myPid())              // Python cannot start twice in one process
            }
            thread(name = "a0lite-watch", isDaemon = true) { follow() }
        }
        return Binder()
    }

    /** The app was closed and no turn runs: the process ends with its Python and the phone model, and its memory is free. */
    override fun onDestroy() {
        super.onDestroy()
        Process.killProcess(Process.myPid())
    }

    /** Follows the turns on a connection of its own (pocket.py's `watch`), once A0 Lite's session socket is there. */
    private fun follow() {
        val began = System.currentTimeMillis()
        while (System.currentTimeMillis() - began < 120_000) {
            val s = LocalSocket()
            val file = Os.getenv("A0LITE_SESSION")?.let { File(A0Lite.run(this), "$it.sock") }      // A0 Lite's own word for its chat, in this process
            if (file != null && runCatching { s.connect(LocalSocketAddress(file.path, LocalSocketAddress.Namespace.FILESYSTEM)) }.isSuccess) {
                runCatching {
                    s.use {
                        watch = s.outputStream
                        tell(WATCH)
                        s.inputStream.bufferedReader().lineSequence().forEach { line ->
                            val e = Json.parseToJsonElement(line).jsonObject
                            main.post { on(e) }
                        }
                    }
                }
                return
            }
            s.close()
            Thread.sleep(200)
        }
        LogCollector.w("A0Lite", "the service found no session to follow")
    }

    /** One line to pocket.py; two threads may answer at once. */
    @Synchronized private fun tell(line: String) {
        runCatching { watch?.apply { write(line.toByteArray()); flush() } }
    }

    private fun on(e: JsonObject) {
        val text = e.str("text").orEmpty()
        when (e.str("event")) {
            "busy" -> {
                val was = working
                fun says(key: String) = (e[key] as? JsonPrimitive)?.booleanOrNull == true
                working = says("running")
                if (was && !working && !says("stopped")) Os.getenv("A0LITE_SESSION")?.let {                      // N2
                    Notices.answer(this, it, A0Lite.title(File(A0Lite.chats(this), it)), lite = true, failed = says("failed"))
                }
                if (working && !shown) {
                    since = System.currentTimeMillis(); doing = "Thinking"
                    try {
                        startForegroundService(Intent(this, javaClass).setAction(RUN))
                    } catch (ex: RuntimeException) {
                        LogCollector.w("A0Lite", "no foreground service: ${ex.message}")
                    }
                } else if (!working && shown) {
                    stopForeground(STOP_FOREGROUND_REMOVE); shown = false; stopSelf()
                }
                return
            }
            "work" -> return work.start(e)
            "unwork" -> return work.stop(e)
            "state" -> if (text.isNotBlank()) doing = text else return
            "tool" -> doing = RUNNING
            "ask" -> doing = if (e.str("bill").isNullOrEmpty()) "A command waits for your answer. Open the app to allow or deny it."
                else "A picture waits for your answer. Open the app."
            "asked" -> doing = "Thinking"
            else -> return
        }
        if (shown) getSystemService(NotificationManager::class.java).notify(note, notification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            thread { tell(STOP) }
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "A0 Lite tasks", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)                             // DEFAULT so Stop shows unfolded (VoiceService); silent
                enableVibration(false)
            })
        try {
            startForeground(note, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            shown = true
        } catch (ex: RuntimeException) {
            LogCollector.w("A0Lite", "startForeground refused: ${ex.message}")
        }
        if (!working) {                                         // the turn ended before Android started the service
            stopForeground(STOP_FOREGROUND_REMOVE); shown = false; stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_agent)
            .setContentTitle("A0 Lite is working")
            .setContentText(doing)
            .setWhen(since).setShowWhen(true).setUsesChronometer(true)
            .setOngoing(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    companion object {
        /** R8: what the notification and the chat's working row say while a command runs; the command is not shown. */
        const val RUNNING = "Running a command"
        const val ACTION_STOP = "io.github.king0james0.a0pocket.lite.STOP"
        const val NOTIFICATION_ID = 8
        private const val RUN = "io.github.king0james0.a0pocket.lite.RUN"
        private const val CHANNEL = "a0lite_task"
        private const val STOP = "{\"type\": \"pocket\", \"action\": \"stop\"}\n"
        private const val WATCH = "{\"type\": \"pocket\", \"action\": \"watch\"}\n"
    }
}

/** The second and the third chat that work at the same time, each in its own process. */
class A0LiteService2 : A0LiteService()
class A0LiteService3 : A0LiteService()
