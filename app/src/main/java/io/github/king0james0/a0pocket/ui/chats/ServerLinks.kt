package io.github.king0james0.a0pocket.ui.chats

import java.net.URLDecoder

/**
 * B4: the files a reply names, read the way Agent Zero's own web page reads them (`webui/js/messages.js`, v2.16):
 * `img://<path>` is a picture, `file://<path>` a download, and a bare absolute path with a file ending is a file.
 * The app gets each one through the plugin's `files_get` route; the route decides what the phone may read.
 */
object ServerLinks {
    /** The reply's text without its `![..](img://..)` pictures, and the server paths of its pictures and files. */
    data class Found(val text: String, val pictures: List<String>, val files: List<String>)

    sealed interface Target {
        data class Web(val url: String) : Target
        data class File(val path: String) : Target
        data object Other : Target
    }

    private const val BOX = "```[\\s\\S]*?```"
    private val IMAGE_MD = Regex(BOX + """|!\[[^\]]*]\(\s*img://[^)\s]+\s*\)""")     // a code box first, so it stays whole
    // L1: only an absolute path with a file ending is a file; "file://" alone, or file://report, is a word in a sentence
    private const val PATH = """(/[^)\s"'<>`]*\.[a-zA-Z0-9]{1,12})(?![a-zA-Z0-9/])"""
    private val IMG = Regex("img://$PATH")
    private val FILE = Regex("file://$PATH")
    private const val PART = """[a-zA-Z0-9_.~@%+=,()\-]+(?: [a-zA-Z0-9_.~@%+=,()\-]+)*"""
    private val BARE = Regex("""(?<=^|[> `'"\n])(/(?:$PART/)*$PART\.[a-zA-Z0-9]{1,12})(?=$|[\s.,;:!?)\]}'"`])""")
    private val FENCE = Regex(BOX)
    private const val MAX = 10                   // rows under one reply; a longer list stays in the text

    fun find(reply: String): Found {
        val pictures = LinkedHashSet<String>()
        IMG.findAll(FENCE.replace(reply, "")).forEach { pictures += decode(it.groupValues[1]) }
        val text = IMAGE_MD.replace(reply) { if (it.value.startsWith("```")) it.value else "" }
        val plain = FENCE.replace(text, "")
        val files = LinkedHashSet<String>()
        FILE.findAll(plain).forEach { files += decode(it.groupValues[1]) }
        BARE.findAll(plain).forEach { files += it.groupValues[1] }
        files.removeAll(pictures)
        return Found(text, pictures.take(MAX), files.take(MAX))
    }

    /** What a tap on a link in a reply does: a web page opens in the browser, a server file downloads, anything else is refused. */
    fun target(uri: String): Target = when {
        uri.startsWith("https://", ignoreCase = true) || uri.startsWith("http://", ignoreCase = true) -> Target.Web(uri)
        uri.startsWith("file://", ignoreCase = true) -> Target.File(decode(uri.substring(7)))
        uri.startsWith("img://", ignoreCase = true) -> Target.File(decode(uri.substring(6)))
        else -> Target.Other
    }

    /** The file's own name, for its row. */
    fun name(path: String): String = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}
