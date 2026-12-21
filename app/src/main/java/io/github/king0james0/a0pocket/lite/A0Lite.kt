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
import io.github.king0james0.a0pocket.BuildConfig
import io.github.king0james0.a0pocket.MainActivity
import io.github.king0james0.a0pocket.R
import io.github.king0james0.a0pocket.api.models.PocketMessage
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
    const val VERSION = "0.13.1"
    /** In a command bubble's text: the command, this character, then what it printed. */
    const val OUTPUT = '\u0000'
    /** Debug builds only: a test's throwaway certificate authority, trusted by Python next to Android's own. */
    const val TEST_CA = "a0lite-test-ca.pem"
    private val turnedOff = listOf("a0lite/update", "a0lite/codex", "a0lite/tips")   // self-update, ChatGPT sign-in, terminal tips
    private val extensions = listOf("pocket.py", "responses.py")   // the bridge; OpenAI's Responses API (P-1 = A)

    fun home(context: Context) = File(context.filesDir, "a0lite")       // A0LITE_HOME: chats, config, the session socket
    fun work(context: Context) = File(context.filesDir, "work")         // the folder the agent works in
    fun chats(context: Context) = File(home(context), "chats")
    fun run(context: Context) = File(home(context), "run")              // pocket.py moves A0 Lite's session folder here
    fun root(context: Context) = File(home(context), "config/.a0lite")  // A0 Lite's personal config root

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
        LiteModel.saved.value?.let {
            config = LiteModel.configure(config, it)
            val key = if (it.kind == LiteModel.Kind.CHATGPT) ChatGpt.account.value?.access.orEmpty() else it.key   // L6: the app renews it (LiteLink)
            Os.setenv(it.kind.variable, key, true)
        }
        val plugins = (config["plugins"] as? JsonObject).orEmpty() + turnedOff.associateWith { JsonPrimitive(false) }
        file.writeText(JsonObject(config + ("plugins" to JsonObject(plugins))).toString())
        Os.setenv("A0LITE_HOME", home(context).path, true)
        Os.setenv("HOME", context.filesDir.path, true)
        // R5: python3 and python in the shell run the app's own Python (liba0py.so, src/main/cpp/a0py.c)
        val lib = context.applicationInfo.nativeLibraryDir
        val bin = File(home(context), "bin").apply { mkdirs() }
        for (name in listOf("python3", "python")) File(bin, name).let { it.delete(); Os.symlink("$lib/liba0py.so", it.path) }
        Os.setenv("PATH", "${bin.path}:${System.getenv("PATH")}", true)
        Os.setenv("PYTHONHOME", python.path, true)
        Os.setenv("LD_LIBRARY_PATH", lib, true)
        if (BuildConfig.DEBUG) File(context.filesDir, TEST_CA).takeIf { it.isFile }?.let { File(python, "cacerts.pem").appendText(it.readText()) }
    }

    /** A0 Lite's command line: a new chat, saved at once, or the saved chat [chat] where it stopped. */
    fun args(python: File, chat: String?): List<String> =
        listOf(File(python, "app/a0lite/__main__.py").path, "--isolated") + (chat?.let { listOf("resume", it) } ?: emptyList())

    /**
     * A saved chat's `messages.jsonl` as the chat screen's messages: the user's texts, the replies, and each command
     * the agent ran with what it printed ([OUTPUT] between them). The system prompt is not shown. A0 Lite keeps no
     * time per message: each gets [time], the seconds when the file was last written.
     */
    fun messages(lines: List<String>, time: Double = 0.0): List<PocketMessage> {
        data class Row(val role: String, var text: String, val call: String = "")
        val rows = mutableListOf<Row>()
        for (line in lines) {
            val m = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
            when (m.str("role")) {
                "user" -> rows += Row("user", text(m["content"]))
                "assistant" -> {
                    text(m["content"]).takeIf { it.isNotBlank() }?.let { rows += Row("assistant", it) }
                    (m["tool_calls"] as? JsonArray).orEmpty().forEach { c ->
                        val call = c.jsonObject
                        val f = call["function"]?.jsonObject
                        rows += Row("command", command(f?.str("name").orEmpty(), f?.str("arguments").orEmpty()) + OUTPUT, call.str("id").orEmpty())
                    }
                }
                "tool" -> rows.lastOrNull { it.role == "command" && it.call == m.str("tool_call_id") }?.let { it.text += text(m["content"]) }
            }
        }
        return rows.mapIndexed { i, r -> PocketMessage(i + 1, "${i + 1}", r.role, r.text, time, true) }
    }

    private fun command(tool: String, arguments: String): String {
        val args = runCatching { Json.parseToJsonElement(arguments).jsonObject }.getOrNull()
        val line = args?.str("command")?.takeIf { it.isNotBlank() } ?: args?.str("input")?.let { "(input) $it" }
        return if (tool == "terminal" && line != null) line else "$tool $arguments".trim()
    }

    private fun text(content: kotlinx.serialization.json.JsonElement?): String = when (content) {
        is JsonPrimitive -> content.contentOrNull.orEmpty()
        is JsonArray -> content.mapNotNull { (it as? JsonObject)?.str("text") }.joinToString("\n")
        else -> ""
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
}

/**
 * Runs A0 Lite in the app's own second process (`:a0lite`, AndroidManifest.xml): Python runs once per process and
 * A0 Lite holds one chat per process, so the app ends this process to open another chat (LiteLink). Bound: it lives
 * while the app holds it. L10: while a turn runs it is also started and in the foreground (type specialUse), with a
 * notification that says what runs and has Stop, so Android does not freeze or end the turn in the background.
 */
class A0LiteService : Service() {
    private var started = false
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var watch: OutputStream? = null
    private var working = false                                      // main thread from here down
    private var shown = false
    private var since = 0L
    private var doing = "Thinking"

    override fun onBind(intent: Intent): IBinder {
        if (!started) {
            started = true
            val chat = intent.getStringExtra(EXTRA_CHAT)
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

    /** Follows the turns on a connection of its own (pocket.py's `watch`), once A0 Lite's session socket is there. */
    private fun follow() {
        val began = System.currentTimeMillis()
        while (System.currentTimeMillis() - began < 120_000) {
            val s = LocalSocket()
            val file = A0Lite.run(this).listFiles { f -> f.name.endsWith(".sock") }?.firstOrNull()
            if (file != null && runCatching { s.connect(LocalSocketAddress(file.path, LocalSocketAddress.Namespace.FILESYSTEM)) }.isSuccess) {
                runCatching {
                    s.use {
                        watch = s.outputStream.apply { write(WATCH.toByteArray()); flush() }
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

    private fun on(e: JsonObject) {
        val text = e.str("text").orEmpty()
        when (e.str("event")) {
            "busy" -> {
                working = (e["running"] as? JsonPrimitive)?.booleanOrNull == true
                if (working && !shown) {
                    since = System.currentTimeMillis(); doing = "Thinking"
                    try {
                        startForegroundService(Intent(this, A0LiteService::class.java).setAction(RUN))
                    } catch (ex: RuntimeException) {
                        LogCollector.w("A0Lite", "no foreground service: ${ex.message}")
                    }
                } else if (!working && shown) {
                    stopForeground(STOP_FOREGROUND_REMOVE); shown = false; stopSelf()
                }
                return
            }
            "state" -> if (text.isNotBlank()) doing = text else return
            "tool" -> doing = "Running: $text"
            "ask" -> doing = "A command waits for your answer. Open the app to allow or deny it."
            "asked" -> doing = "Thinking"
            else -> return
        }
        if (shown) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            thread { runCatching { watch?.apply { write(STOP.toByteArray()); flush() } } }
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "A0 Lite tasks", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)                             // DEFAULT so Stop shows unfolded (VoiceService); silent
                enableVibration(false)
            })
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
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
        val stop = PendingIntent.getService(this, 0, Intent(this, A0LiteService::class.java).setAction(ACTION_STOP),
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
        const val EXTRA_CHAT = "chat"
        const val ACTION_STOP = "io.github.king0james0.a0pocket.lite.STOP"
        const val NOTIFICATION_ID = 8
        private const val RUN = "io.github.king0james0.a0pocket.lite.RUN"
        private const val CHANNEL = "a0lite_task"
        private const val STOP = "{\"type\": \"pocket\", \"action\": \"stop\"}\n"
        private const val WATCH = "{\"type\": \"pocket\", \"action\": \"watch\"}\n"
    }
}
