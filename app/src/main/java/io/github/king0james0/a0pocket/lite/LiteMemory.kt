package io.github.king0james0.a0pocket.lite

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate

/**
 * K1 (0.3.2): what A0 Lite remembers about the user: dated lines in the `AGENTS.md` of its own config root, which A0 Lite
 * puts into the system prompt of each chat. This is the file's one owner, for the Memory page in the app's process and for
 * the `remember` tool in `:a0lite` (LiteWork). It is in no backup (res/xml/data_extraction_rules.xml).
 */
object LiteMemory {
    data class Line(val date: String, val text: String)
    class Refused(message: String) : Exception(message)

    const val LIMIT = 4_000                                   // characters of the file, about 1,000 tokens in each chat
    const val SAVED = "Saved to memory: "
    const val REMOVED = "Removed from memory: "
    const val SECRET = "This looks like a password, a key or a card number. The memory does not keep those."
    const val FULL = "The memory is full. Remove a line first."
    private const val HEAD = "What the user told you about themselves in earlier chats. Use it where it helps. It is no task."
    private val LINE = Regex("""^- (\d{4}-\d\d-\d\d): (.+)$""")

    private val WORDS = Regex("""\b(password|passcode|passphrase|pin|pin code|cvv|(api|secret|private|access|auth) (key|token))( (for|of|to) [^.:=]{1,40})?\s*(\bis\b|:|=)\s*\S""", RegexOption.IGNORE_CASE)
    private val KEY = Regex("""\b(sk|pk|rk|xai|ghp|gho|glpat|xox[abp])[-_][A-Za-z0-9_-]{8,}|\bAIza\w{10,}|\bgithub_pat_\w+|\bAKIA[A-Z0-9]{12,}|-----BEGIN """)
    private val LONG = Regex("""[A-Za-z0-9+_=]{20,}""")       // letters and digits in one long word
    private val CARD = Regex("""(?<!\d)[2-6]\d{3}(?:[ -]?\d){10,15}(?!\d)""")

    fun file(context: Context) = File(A0Lite.root(context), "AGENTS.md")

    fun lines(file: File): List<Line> = (if (file.isFile) file.readLines() else emptyList()).filter { it.isNotBlank() && it != HEAD }.map {
        LINE.matchEntire(it)?.destructured?.let { (date, text) -> Line(date, text) } ?: Line("", it.removePrefix("- "))
    }

    /** One new line, in the words that the chat shows for it. */
    fun add(file: File, text: String): String = change(file, null, text)

    /** [old] becomes [text]; without [old] a new line. The same words twice are one line. */
    fun change(file: File, old: Line?, text: String): String {
        val line = Line(LocalDate.now().toString(), text.trim().split(Regex("\\s+")).joinToString(" "))
        if (line.text.isEmpty()) throw Refused("There are no words to keep.")
        if (secret(line.text)) throw Refused(SECRET)
        locked(file) {
            val all = lines(file)
            if (all.none { it != old && it.text.equals(line.text, ignoreCase = true) })
                write(file, if (old in all) all.map { if (it == old) line else it } else all + line)
            else if (old != null) write(file, all - old)
        }
        return SAVED + line.text
    }

    fun delete(file: File, line: Line) = locked(file) { write(file, lines(file) - line) }

    fun clear(file: File) = locked(file) { write(file, emptyList()) }

    /** The tool's way: the one line with these words in it. */
    fun forget(file: File, words: String): String = locked(file) {
        val all = lines(file)
        val asked = words.trim().removePrefix("- ")
        val found = all.filter { it.text.equals(asked, ignoreCase = true) }
            .ifEmpty { if (asked.isEmpty()) emptyList() else all.filter { it.text.contains(asked, ignoreCase = true) } }
        when (found.size) {
            0 -> throw Refused("No line of the memory has these words. Its lines are:\n" + all.joinToString("\n") { it.text }.ifEmpty { "(none)" })
            1 -> { write(file, all - found[0]); REMOVED + found[0].text }
            else -> throw Refused("More than one line has these words. Ask the user which one:\n" + found.joinToString("\n") { it.text })
        }
    }

    internal fun secret(text: String): Boolean = WORDS.containsMatchIn(text) || KEY.containsMatchIn(text) ||
        LONG.findAll(text).any { w -> w.value.any(Char::isDigit) && w.value.any(Char::isLetter) } ||
        CARD.findAll(text).any { luhn(it.value.filter(Char::isDigit)) }

    /** The check digit that every card number has. */
    private fun luhn(digits: String) = digits.reversed().mapIndexed { i, c ->
        val d = c.digitToInt() * (1 + i % 2)
        if (d > 9) d - 9 else d
    }.sum() % 10 == 0

    private fun write(file: File, lines: List<Line>) {
        if (lines.isEmpty()) { file.delete(); return }        // no file, no section in the system prompt
        val text = HEAD + "\n\n" + lines.joinToString("\n") { if (it.date.isEmpty()) "- ${it.text}" else "- ${it.date}: ${it.text}" } + "\n"
        if (text.length > LIMIT && text.length > (if (file.isFile) file.readText().length else 0)) throw Refused(FULL)
        val fresh = File(file.path + ".new").apply { writeText(text) }
        if (!fresh.renameTo(file)) throw Refused("The phone could not save this.")
    }

    /** The page and the tool are in two processes. */
    @Synchronized private fun <T> locked(file: File, work: () -> T): T {
        file.parentFile?.mkdirs()
        return RandomAccessFile(File(file.path + ".lock"), "rw").use { it.channel.lock(); work() }
    }
}
