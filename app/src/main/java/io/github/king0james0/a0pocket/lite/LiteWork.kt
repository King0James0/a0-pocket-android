package io.github.king0james0.a0pocket.lite

import android.content.Context
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * W0 (0.3.2): what a Python tool asks Android to do (pocket.py's `android`), in the process that runs A0 Lite. Each request
 * gets one answer through [tell]: a file with the text, which Python deletes, or a sentence. Main thread.
 */
class LiteWork(private val context: Context, private val tell: (JsonObject) -> Unit) {
    private val running = mutableMapOf<String, () -> Unit>()

    fun start(e: JsonObject) {
        val id = e.str("id") ?: return
        when (e.str("kind")) {
            "page" -> running[id] = LiteWeb.load(context, e.str("url").orEmpty()) { page ->
                if (running.remove(id) != null) thread(name = "a0lite-work") {
                    if (page == null) fail(id, CLOSED) else done(id, page.html, "url" to page.url)
                }
            }
            "document" -> thread(name = "a0lite-work") {
                try {
                    val doc = LiteDocs.read(File(e.str("path").orEmpty()))
                    done(id, doc.text)
                } catch (ex: LiteDocs.Unreadable) {
                    fail(id, ex.message.orEmpty())
                }
            }
            "remember" -> thread(name = "a0lite-work") {
                val file = LiteMemory.file(context)
                val text = e.str("text").orEmpty()
                try {
                    done(id, if (e.str("forget") == "true") LiteMemory.forget(file, text) else LiteMemory.add(file, text))
                } catch (ex: LiteMemory.Refused) {
                    fail(id, ex.message.orEmpty())
                } catch (_: IOException) {
                    fail(id, "The phone could not save this.")
                }
            }
            else -> fail(id, "This version of the app cannot do that.")
        }
    }

    /** The tool waits no longer: Stop, or its time is over. */
    fun stop(e: JsonObject) { running.remove(e.str("id"))?.invoke() }

    private fun done(id: String, text: String, vararg more: Pair<String, String>) {
        try {
            val file = File.createTempFile("work", ".txt", context.cacheDir).apply { writeText(text) }
            answer(id, "file" to file.path, *more)
        } catch (_: IOException) {
            fail(id, "The phone has no space for it.")
        }
    }

    private fun fail(id: String, why: String) = answer(id, "error" to why)

    private fun answer(id: String, vararg fields: Pair<String, String>) =
        tell(JsonObject(mapOf("type" to JsonPrimitive("pocket"), "action" to JsonPrimitive("worked"), "id" to JsonPrimitive(id.toInt())) +
            fields.associate { (k, v) -> k to JsonPrimitive(v) }))

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    private companion object { const val CLOSED = "This site did not let the app read it." }
}
