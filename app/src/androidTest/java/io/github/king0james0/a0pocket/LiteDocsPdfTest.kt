package io.github.king0james0.a0pocket

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.king0james0.a0pocket.lite.A0Lite
import io.github.king0james0.a0pocket.lite.LiteDocs
import io.github.king0james0.a0pocket.lite.LiteMedia
import io.github.king0james0.a0pocket.lite.LiteModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** F1, F2 with Android's own PDF reader and XML parser: what the model gets for a document. The kinds in detail: LiteDocsTest. */
@RunWith(AndroidJUnit4::class)
class LiteDocsPdfTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext.applicationContext
    private val uploads = File(A0Lite.work(app), "uploads")

    @Before fun setUp() { uploads.deleteRecursively(); uploads.mkdirs(); LiteModel.clear() }
    @After fun tearDown() { uploads.deleteRecursively(); LiteModel.clear() }

    private fun pdf(name: String, pages: List<List<String>>, scanned: Boolean = false) = File(uploads, name).also { f ->
        val doc = PdfDocument()
        pages.forEachIndexed { i, lines ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            val paint = Paint().apply { textSize = 12f; color = Color.BLACK }
            if (scanned) page.canvas.drawBitmap(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(255, 128, 0)) }, 50f, 50f, null)
            else lines.forEachIndexed { n, line -> page.canvas.drawText(line, 40f, 60f + n * 14, paint) }
            doc.finishPage(page)
        }
        f.outputStream().use(doc::writeTo)
        doc.close()
    }

    private fun asset(name: String) = File(uploads, name).also { f -> test.context.assets.open(name).use { i -> f.outputStream().use(i::copyTo) } }
    private fun given(file: File) = runBlocking { LiteMedia.given(app, file) }

    @Test fun aPdfGivesTheTextOfEachPageWithItsNumber() {
        val g = given(pdf("three.pdf", listOf(listOf("The red fox", "sleeps here."), listOf(), listOf("MARMALADE 7341"))))
        assertTrue("${g.parts}", g.parts.isEmpty())
        assertNull("the user's bubble gets no words of it", g.words)
        val text = g.document!!
        assertTrue(text, text.startsWith("(3 pages)\n[page 1]\nThe red fox"))
        assertTrue(text, text.indexOf("sleeps here.") in text.indexOf("red fox")..text.indexOf("[page 3]\nMARMALADE 7341"))
        assertTrue("an empty page has no row: $text", "[page 2]" !in text)
        assertEquals("the whole text is a file too", text.substringAfter('\n'), File(uploads, "text/three.pdf.txt").readText())
    }

    /** 200 pages: the first part goes with the message, all of it into a file; a small model gets less. */
    @Test fun aLongPdfGoesAsItsFirstPartAndAFile() {
        val file = pdf("long.pdf", List(200) { p -> List(40) { "Page ${p + 1} line $it says something quite plain about gardens." } })
        val began = System.currentTimeMillis()
        val text = given(file).document!!
        Log.i("LiteDocsPdfTest", "200 pages, ${File(uploads, "text/long.pdf.txt").length()} characters in ${System.currentTimeMillis() - began} ms")
        assertTrue(text.take(200), text.startsWith("(200 pages; this is the first part, ") && "are in uploads/text/long.pdf.txt). For a question about the rest, call helper with this file.\n" in text)
        assertTrue("${text.length}", text.length in 30_000..30_200)
        assertTrue("the file has the end", "Page 200 line 39 says" in File(uploads, "text/long.pdf.txt").readText())
        LiteModel.save(LiteModel.Choice(LiteModel.Kind.PHONE, "https://127.0.0.1:9/v1", "Qwen3.5 0.8B", ""))
        assertTrue("the phone model's part is short", given(file).document!!.length in 6_000..6_200)
    }

    @Test fun aScannedPdfGoesAsPicturesOfItsFirstPages() {
        val scan = pdf("scan.pdf", List(12) { emptyList() }, scanned = true)
        val g = given(scan)
        assertEquals("(12 pages, no text: pictures of the first 10)", g.document)
        assertEquals(10, g.parts.size)
        assertTrue(g.parts.all { it.file == scan && it.data != scan && it.type == "image/jpeg" })
        val page = BitmapFactory.decodeFile(g.parts[0].data.path)
        assertEquals("the longest side", 1500, maxOf(page.width, page.height))
        val orange = page.getPixel(page.width * 150 / 595, page.height * 150 / 842)
        assertTrue("the scan is on it", Color.red(orange) > 230 && Color.blue(orange) < 40)
        assertTrue("on white paper", Color.blue(page.getPixel(5, 5)) > 230)
        g.parts.forEach { it.data.delete() }

        LiteModel.save(LiteModel.Choice(LiteModel.Kind.PHONE, "https://127.0.0.1:9/v1", "Qwen3.5 0.8B", ""))
        assertEquals("a model that cannot see", LiteMedia.Given(emptyList(), LiteDocs.SCANNED_UNSEEN), given(scan))
    }

    @Test fun aPdfThatCannotBeReadSaysWhy() {
        assertEquals(LiteDocs.LOCKED, given(asset("locked.pdf")).words)
        assertEquals(LiteDocs.BROKEN, given(File(uploads, "no.pdf").apply { writeText("not a pdf") }).words)
        assertEquals(LiteDocs.BROKEN, given(File(uploads, "empty.pdf").apply { writeText("") }).words)
    }

    /** Android's XML parser is not the PC's: the real files once more, and the refused DOCTYPE. */
    @Test fun officeFilesReadTheSameOnAndroid() {
        assertEquals("(Word document)\nGarden plan\nWater the tomatoes & beans.\n- Buy seeds\n- Dig a bed\nPlant | Rows |\nCarrot | 4 |\nLast line é 日本.",
            given(asset("real.docx")).document!!.replace(Regex("\n+"), "\n"))
        assertEquals("(2 sheets)\n[sheet Harvest]\nDay | Share | Kilos\n2026-07-04 | 25.5% | 12.5\n |  | 25\n\n[sheet Notes]\ndry June", given(asset("real.xlsx")).document)
        assertEquals("(2 slides)\n[slide 1]\nGarden talk\nWhy we dig\n\n[slide 2]\nThank you\nQuestions?", given(asset("real.pptx")).document)
        val bad = File(uploads, "e.docx")
        ZipOutputStream(bad.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml"))
            z.write("""<!DOCTYPE d [<!ENTITY a "aaaaaaaaaa">]><w:document><w:p><w:r><w:t>&a;</w:t></w:r></w:p></w:document>""".toByteArray()); z.closeEntry()
        }
        assertEquals(LiteDocs.BROKEN, given(bad).words)
    }
}
