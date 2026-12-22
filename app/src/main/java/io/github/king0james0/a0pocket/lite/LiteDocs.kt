package io.github.king0james0.a0pocket.lite

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDateTime
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

/**
 * F1, F2 (0.3.2): the text of a PDF (Android's own reader) and of a Word, Excel or PowerPoint file (a zip of XML), so the
 * model reads what the user gave it. No library, and nothing leaves the phone here.
 */
object LiteDocs {
    /** A file with no text to give; the [message] is for the user. */
    class Unreadable(message: String) : IOException(message)

    /** The [text], what it is made of ([size], "12 pages"), and whether [TEXT] cut its end off. */
    data class Doc(val text: String, val size: String, val cut: Boolean)

    const val LOCKED = "This PDF has a password. Remove the password first."
    const val BROKEN = "This file cannot be read."
    const val NO_READER = "This phone's Android cannot read PDF text."
    const val SCANNED_UNSEEN = "This PDF has no text, and your model cannot see pictures."

    private const val TEXT = 5_000_000                       // characters kept of one document
    private const val UNZIPPED = 100_000_000L                // bytes read out of one Office file: a zip bomb ends here
    const val PICTURES = 10                                  // a scanned PDF's pages that go as pictures, as for a video
    private val OLD = mapOf("doc" to ".docx", "xls" to ".xlsx", "ppt" to ".pptx")
    private val KINDS = setOf("pdf", "docx", "xlsx", "pptx") + OLD.keys

    fun knows(file: File) = file.extension.lowercase() in KINDS

    /** The document's text ("" when it has none), or [Unreadable] with the reason. */
    fun read(file: File): Doc {
        val kind = file.extension.lowercase()
        OLD[kind]?.let { throw Unreadable("Save it as $it first.") }
        val out = Out()
        val size = try {
            if (kind == "pdf") pdf(file, out) else Office(file, out).use { if (kind == "docx") it.word() else if (kind == "xlsx") it.sheets() else it.slides() }
        } catch (e: Unreadable) {
            throw e
        } catch (_: SecurityException) {                     // what Android's PDF reader throws for a password
            throw Unreadable(LOCKED)
        } catch (e: Exception) {
            throw Unreadable(BROKEN).apply { initCause(e) }
        }
        return Doc(out.text.toString().replace(Regex("[ \t]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n").trim(), size, out.full)
    }

    private class Out {
        val text = StringBuilder()
        val full get() = text.length >= TEXT
        fun add(s: CharSequence) { text.append(s, 0, minOf(s.length, TEXT - text.length)) }
    }

    /** Android has the reader from Android 15 on, and on 12 to 14 once a Play system update brought extension 13. */
    @SuppressLint("NewApi")
    private fun pdf(file: File, out: Out): String {
        if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) < 13) throw Unreadable(NO_READER)
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRendererPreV(fd).use { pdf ->
                for (i in 0 until pdf.pageCount) {
                    if (out.full) break
                    val words = pdf.openPage(i).use { page -> page.textContents.joinToString("") { it.text } }
                    if (words.isNotBlank()) out.add("[page ${i + 1}]\n${words.replace("\r\n", "\n").replace('\r', '\n').trim()}\n\n")
                }
                return count(pdf.pageCount, "page")
            }
        }
    }

    private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

    /** The first [PICTURES] pages of a PDF as JPEGs in [folder]. */
    fun pages(file: File, folder: File): List<File> = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { pdf ->
            List(minOf(pdf.pageCount, PICTURES)) { i ->
                pdf.openPage(i).use { page ->
                    val scale = 1500f / maxOf(page.width, page.height)            // px: small print stays readable
                    val b = Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    File(folder, "${System.nanoTime()}.jpg").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }; b.recycle() }
                }
            }
        }
    }

    /** The parts of one Office file. */
    private class Office(file: File, private val out: Out) : AutoCloseable {
        private val zip = ZipFile(file)
        private var left = UNZIPPED
        override fun close() = zip.close()

        /**
         * Reads the part [name]; false when the file has none. [start] and [end] get each element's name without its
         * prefix. A part with a DOCTYPE is refused: Office writes none, and entities that grow need one.
         */
        private fun part(name: String, chars: (String) -> Unit = {}, end: (String) -> Unit = {}, start: (String, Attributes) -> Unit): Boolean {
            val entry = zip.getEntry(name) ?: return false
            val handler = object : DefaultHandler2() {
                override fun startElement(uri: String?, local: String?, q: String, a: Attributes) = start(q.substringAfter(':'), a)
                override fun endElement(uri: String?, local: String?, q: String) = end(q.substringAfter(':'))
                override fun characters(ch: CharArray, from: Int, n: Int) = chars(String(ch, from, n))
                override fun startDTD(name: String?, publicId: String?, systemId: String?) { throw SAXException("a DOCTYPE") }
            }
            val reader = SAXParserFactory.newInstance().newSAXParser().xmlReader
            reader.contentHandler = handler
            reader.errorHandler = handler
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
            zip.getInputStream(entry).use { reader.parse(InputSource(capped(it))) }
            return true
        }

        private fun capped(from: InputStream) = object : FilterInputStream(from) {
            override fun read(): Int = super.read().also { if (it >= 0) took(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) took(it) }
            private fun took(n: Int) { left -= n; if (left < 0) throw IOException("too big when unzipped") }
        }

        /** The `r:id` of a sheet or a slide; its own `id` is another number. */
        private fun Attributes.link(): String? = (0 until length).firstOrNull { getQName(it).endsWith(":id") }?.let(::getValue)

        /** Where the links of the part [folder]/[name] lead: id to part. */
        private fun links(folder: String, name: String): Map<String, String> {
            val to = mutableMapOf<String, String>()
            part("$folder/_rels/$name.rels") { e, a ->
                val target = a.getValue("Target")
                if (e == "Relationship" && target != null) to[a.getValue("Id").orEmpty()] = if (target.startsWith("/")) target.drop(1) else "$folder/$target"
            }
            return to
        }

        fun word(): String {
            if (!words("word/document.xml")) throw Unreadable(BROKEN)
            return "Word document"
        }

        /** The paragraphs, lists and tables of a Word document or a slide: both name them alike. */
        private fun words(name: String): Boolean {
            var inText = false
            var cells = 0
            var copy = 0                                       // > 0: inside a second copy of a part, for old programs
            var stops = false                                  // inside the list of tab stops, which are no tabs
            return part(name, chars = { if (inText && copy == 0) out.add(it) }, end = { e ->
                when (e) {
                    "t" -> inText = false
                    "Fallback" -> copy--
                    "tabs", "tabLst" -> stops = false
                    "p" -> if (copy == 0) out.add(if (cells > 0) " " else "\n")
                    "tc" -> { cells--; if (copy == 0) out.add("| ") }
                    "tr" -> if (copy == 0) out.add("\n")
                }
            }) { e, _ ->
                when (e) {
                    "t" -> inText = true
                    "Fallback" -> copy++
                    "tc" -> cells++
                    "tabs", "tabLst" -> stops = true
                    "tab" -> if (copy == 0 && !stops) out.add("\t")
                    "br", "cr" -> if (copy == 0) out.add("\n")
                    "numPr" -> if (copy == 0) out.add("- ")
                }
            }
        }

        fun slides(): String {
            val links = links("ppt", "presentation.xml")
            val slides = mutableListOf<String>()
            if (!part("ppt/presentation.xml") { e, a -> if (e == "sldId") links[a.link()]?.let(slides::add) }) throw Unreadable(BROKEN)
            slides.forEachIndexed { i, slide -> if (!out.full) { out.add("[slide ${i + 1}]\n"); words(slide); out.add("\n") } }
            return count(slides.size, "slide")
        }

        fun sheets(): String {
            val links = links("xl", "workbook.xml")
            val sheets = mutableListOf<Pair<String, String>>()
            var from1904 = false
            if (!part("xl/workbook.xml") { e, a ->
                if (e == "workbookPr") from1904 = a.getValue("date1904") in setOf("1", "true")
                if (e == "sheet") links[a.link()]?.let { sheets += a.getValue("name").orEmpty() to it }
            }) throw Unreadable(BROKEN)
            val shared = shared()
            val formats = formats()
            for ((name, sheet) in sheets) if (!out.full) {
                out.add("[sheet $name]\n")
                rows(sheet, shared, formats, from1904)
                out.add("\n")
            }
            return count(sheets.size, "sheet")
        }

        private fun shared(): List<String> {
            val all = mutableListOf<String>()
            val one = StringBuilder()
            var inText = false
            var sound = false                                   // how a Japanese word is said, beside the word
            part("xl/sharedStrings.xml", chars = { if (inText && !sound) one.append(it) }, end = { e ->
                when (e) { "t" -> inText = false; "rPh" -> sound = false; "si" -> { all += one.toString(); one.clear() } }
            }) { e, _ -> when (e) { "t" -> inText = true; "rPh" -> sound = true } }
            return all
        }

        /** The number format of each cell style. */
        private fun formats(): List<String> {
            val own = mutableMapOf<String, String>()
            val all = mutableListOf<String>()
            var cells = false
            part("xl/styles.xml", end = { if (it == "cellXfs") cells = false }) { e, a ->
                when (e) {
                    "numFmt" -> own[a.getValue("numFmtId").orEmpty()] = a.getValue("formatCode").orEmpty()
                    "cellXfs" -> cells = true
                    "xf" -> if (cells) a.getValue("numFmtId").orEmpty().let { all += own[it] ?: BUILT_IN[it].orEmpty() }
                }
            }
            return all
        }

        private fun rows(name: String, shared: List<String>, formats: List<String>, from1904: Boolean) {
            val value = StringBuilder()
            var inValue = false
            var type = ""
            var format = ""
            var column = -1                                    // the last cell's place in its row; empty cells are left out of the file
            part(name, chars = { if (inValue) value.append(it) }, end = { e ->
                when (e) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        val v = value.toString()
                        out.add(when (type) {
                            "s" -> v.toIntOrNull()?.let(shared::getOrNull).orEmpty()
                            "b" -> if (v == "1") "TRUE" else "FALSE"
                            "str", "inlineStr", "e", "d" -> v
                            else -> shown(v, format, from1904)
                        }.replace('\n', ' '))
                    }
                    "row" -> out.add("\n")
                }
            }) { e, a ->
                when (e) {
                    "row" -> column = -1
                    "c" -> {
                        val at = a.getValue("r")?.let(::columnOf) ?: (column + 1)
                        repeat(at - maxOf(column, 0)) { out.add(" | ") }
                        column = at
                        value.clear(); type = a.getValue("t").orEmpty()
                        format = a.getValue("s")?.toIntOrNull()?.let(formats::getOrNull).orEmpty()
                    }
                    "v", "t" -> inValue = true
                }
            }
        }
    }

    /** "C7" is column 2. */
    internal fun columnOf(cell: String) = cell.takeWhile { it in 'A'..'Z' }.fold(0) { n, c -> n * 26 + (c - 'A' + 1) } - 1

    /** Excel's own formats that show a number as something else, by their number (ECMA-376, 18.8.30). */
    private val BUILT_IN = mapOf("9" to "0%", "10" to "0.00%", "14" to "yyyy-mm-dd", "15" to "yyyy-mm-dd", "16" to "yyyy-mm-dd", "17" to "yyyy-mm-dd",
        "18" to "h:mm", "19" to "h:mm", "20" to "h:mm", "21" to "h:mm:ss", "22" to "yyyy-mm-dd h:mm", "45" to "h:mm:ss", "46" to "[h]:mm:ss", "47" to "h:mm:ss")

    /** A cell's number as its reader sees it: a date, a time, a percentage, or the number without its rounding error. */
    internal fun shown(v: String, format: String, from1904: Boolean): String {
        val n = v.toBigDecimalOrNull()?.round(MathContext(15)) ?: return v
        val seconds = n.multiply(BigDecimal(86_400)).setScale(0, RoundingMode.HALF_UP)
        if (format.startsWith("[h", ignoreCase = true)) seconds.toLong().let { return "%d:%02d:%02d".format(it / 3600, it / 60 % 60, it % 60) }   // a duration
        val code = format.replace(Regex("\"[^\"]*\"|\\\\.|\\[[^]]*]"), "").lowercase()
        val day = code.any { it in "yd" }
        val time = code.any { it in "hs" }
        if ((day || time) && n.signum() >= 0 && n < BigDecimal(2_958_466)) {        // the day after 9999-12-31, Excel's last
            val base = if (from1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
            val at = base.plusSeconds(seconds.toLong())
            return listOfNotNull(at.toLocalDate().toString().takeIf { day }, at.toLocalTime().toString().takeIf { time }).joinToString(" ")
        }
        return if ('%' in code) plain(n.movePointRight(2)) + "%" else plain(n)
    }

    private fun plain(n: BigDecimal) = if (n.signum() == 0) "0" else n.stripTrailingZeros().toPlainString()
}
