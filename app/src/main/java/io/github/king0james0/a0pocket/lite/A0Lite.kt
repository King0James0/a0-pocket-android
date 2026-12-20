package io.github.king0james0.a0pocket.lite

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.system.Os
import io.github.king0james0.a0pocket.BuildConfig
import io.github.king0james0.a0pocket.api.models.PocketMessage
import io.github.king0james0.a0pocket.python.PythonRuntime
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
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

    fun home(context: Context) = File(context.filesDir, "a0lite")       // A0LITE_HOME: chats, config, the session socket
    fun work(context: Context) = File(context.filesDir, "work")         // the folder the agent works in
    fun chats(context: Context) = File(home(context), "chats")
    fun run(context: Context) = File(home(context), "run")              // pocket.py moves A0 Lite's session folder here
    fun root(context: Context) = File(home(context), "config/.a0lite")  // A0 Lite's personal config root

    /** Before Python starts, in the process that runs A0 Lite: its folders, the bridge, and the plugins it does not use. */
    fun prepare(context: Context, python: File) {
        val root = root(context)
        File(root, "extensions").mkdirs()
        work(context).mkdirs()
        File(python, "app/pocket.py").copyTo(File(root, "extensions/pocket.py"), overwrite = true)
        val file = File(root, "config.json")
        val config = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrDefault(JsonObject(emptyMap()))
        val plugins = (config["plugins"] as? JsonObject).orEmpty() + turnedOff.associateWith { JsonPrimitive(false) }
        file.writeText(JsonObject(config + ("plugins" to JsonObject(plugins))).toString())
        Os.setenv("A0LITE_HOME", home(context).path, true)
        Os.setenv("HOME", context.filesDir.path, true)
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
 * A0 Lite holds one chat per process, so the app ends this process to open another chat (LiteLink). Bound, not
 * started: it lives while the app holds it.
 */
class A0LiteService : Service() {
    private var started = false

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
        }
        return Binder()
    }

    companion object {
        const val EXTRA_CHAT = "chat"
    }
}
