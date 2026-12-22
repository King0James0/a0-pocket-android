package io.github.king0james0.a0pocket.ui.chats

import java.io.File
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

    // A0 Lite's models link a file on the phone as markdown, `sandbox:<path>` (ChatGPT's own form) or the bare path
    private val LINK = Regex(BOX + """|(!?)\[[^\]]*]\(\s*<?([^)\s>]+)>?(?:\s+"[^"]*")?\s*\)""")
    private val NAMED = Regex("""(?<![\w/.:~\-])(?:sandbox:|file://|img://)?$PATH""")
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    /**
     * P2, P3: the same for a reply of A0 Lite, whose files are on this phone. [file] gives the file behind a path, or
     * null for one that is not there or not A0 Lite's to show (LiteFiles.find). A picture drawn in the reply is always in
     * the answer, so one that is gone says so; any other path only when its file is there.
     */
    fun findLocal(reply: String, file: (String) -> File?): Found {
        val pictures = LinkedHashSet<String>()
        val files = LinkedHashSet<String>()
        fun add(path: String) { if (isPicture(path)) pictures += path else files += path }
        val text = LINK.replace(reply) { m ->
            val path = (target(m.groupValues[2], lite = true) as? Target.File)?.path          // none: a code box, a web link
            val drawn = path != null && m.groupValues[1] == "!"
            path?.let { file(it)?.path ?: it.takeIf { drawn } }?.let(::add)
            if (drawn) "" else m.value
        }
        NAMED.findAll(LINK.replace(reply, " ")).forEach { m -> (file(m.groupValues[1]) ?: file(decode(m.groupValues[1])))?.let { add(it.path) } }
        return Found(text, pictures.take(MAX), files.take(MAX))
    }

    fun isPicture(path: String) = path.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "svg")

    /**
     * What a tap on a link in a reply does: a web page opens in the browser, a server file downloads, anything else is
     * refused. In an A0 Lite chat ([lite]) `sandbox:` and a path without a scheme are files too.
     */
    fun target(uri: String, lite: Boolean = false): Target = when {
        uri.startsWith("https://", ignoreCase = true) || uri.startsWith("http://", ignoreCase = true) -> Target.Web(uri)
        uri.startsWith("file://", ignoreCase = true) -> Target.File(decode(uri.substring(7)))
        uri.startsWith("img://", ignoreCase = true) -> Target.File(decode(uri.substring(6)))
        lite && uri.startsWith("sandbox:", ignoreCase = true) -> Target.File(decode(uri.substring(8)).replace(Regex("^/{2,}"), "/"))
        lite && uri.isNotEmpty() && !uri.startsWith("#") && !SCHEME.containsMatchIn(uri) -> Target.File(decode(uri))
        else -> Target.Other
    }

    /** The file's own name, for its row. */
    fun name(path: String): String = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}
