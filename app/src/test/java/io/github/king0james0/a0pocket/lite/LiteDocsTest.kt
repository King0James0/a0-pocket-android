package io.github.king0james0.a0pocket.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** F2: Word, Excel and PowerPoint files as text, and the message that carries it. PDF needs Android: LiteDocsPdfTest. */
class LiteDocsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun file(name: String, vararg parts: Pair<String, String>): File = File(folder.root, name).also { f ->
        ZipOutputStream(f.outputStream()).use { z -> parts.forEach { (n, xml) -> z.putNextEntry(ZipEntry(n)); z.write(xml.toByteArray()); z.closeEntry() } }
    }

    private fun why(file: File) = runCatching { LiteDocs.read(file) }.exceptionOrNull().let { assertTrue("$it", it is LiteDocs.Unreadable); it!!.message }

    private fun word(body: String) = "word/document.xml" to
        """<?xml version="1.0"?><w:document xmlns:w="w" xmlns:mc="mc"><w:body>$body</w:body></w:document>"""
    private fun p(text: String, before: String = "") = "<w:p>$before<w:r><w:t>$text</w:t></w:r></w:p>"

    @Test fun aWordFileGivesItsParagraphsListsAndTables() {
        val list = """<w:pPr><w:tabs><w:tab w:val="left"/></w:tabs><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr>"""
        val doc = LiteDocs.read(file("a.docx", word(p("Shopping &amp; more") + p("milk", list) + p("bread", list) +
            "<w:tbl><w:tr><w:tc>${p("Item")}</w:tc><w:tc>${p("Price")}</w:tc></w:tr><w:tr><w:tc>${p("milk")}</w:tc><w:tc>${p("2")}</w:tc></w:tr></w:tbl>" +
            "<w:p><w:r><w:t>left</w:t><w:tab/><w:t>right</w:t><w:br/><w:t>below</w:t></w:r><w:r><w:delText>deleted words</w:delText></w:r></w:p>" +
            "<mc:AlternateContent><mc:Choice>${p("box")}</mc:Choice><mc:Fallback>${p("box")}</mc:Fallback></mc:AlternateContent>")))
        assertEquals("Shopping & more\n- milk\n- bread\nItem | Price |\nmilk | 2 |\nleft\tright\nbelow\nbox", doc.text)
        assertEquals("Word document", doc.size)
        assertFalse(doc.cut)
        assertEquals("CONTROL: an empty one is no error", "", LiteDocs.read(file("empty.docx", word("<w:p/>"))).text)
    }

    @Test fun anExcelFileGivesEachSheetWithTheValuesAPersonSees() {
        val styles = """<styleSheet><numFmts><numFmt numFmtId="164" formatCode="dd/mm/yyyy"/><numFmt numFmtId="165" formatCode="&quot;days &quot;0"/></numFmts>
            <cellStyleXfs><xf numFmtId="9"/></cellStyleXfs>
            <cellXfs><xf numFmtId="0"/><xf numFmtId="164"/><xf numFmtId="10"/><xf numFmtId="165"/><xf numFmtId="22"/></cellXfs></styleSheet>"""
        val one = """<worksheet><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="D1" t="inlineStr"><is><t>far</t></is></c></row>
            <row r="2"><c r="A2" s="1"><v>46378</v></c><c r="B2"><f>0.1+0.2</f><v>0.30000000000000004</v></c><c r="C2" s="2"><v>0.255</v></c></row>
            <row r="4"><c r="A4" s="3"><v>7</v></c><c r="B4" s="4"><v>46378.5</v></c><c r="C4" t="b"><v>1</v></c><c r="D4" t="e"><v>#DIV/0!</v></c></row>
            </sheetData></worksheet>"""
        val doc = LiteDocs.read(file("a.xlsx",
            "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets><sheet name="Costs" sheetId="7" r:id="rId2"/><sheet name="Notes" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="/xl/worksheets/sheet1.xml"/><Relationship Id="rId2" Target="worksheets/sheet2.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst><si><t>When</t></si><si><r><t>How </t></r><r><t>much</t></r><rPh><t>SOUND</t></rPh></si></sst>""",
            "xl/styles.xml" to styles, "xl/worksheets/sheet2.xml" to one,
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row><c t="str"><v>first</v></c><c><v>2</v></c></row></sheetData></worksheet>"""))
        assertEquals("[sheet Costs]\nWhen | How much |  | far\n2026-12-22 | 0.3 | 25.5%\n7 | 2026-12-22 12:00 | TRUE | #DIV/0!\n\n[sheet Notes]\nfirst | 2", doc.text)
        assertEquals("2 sheets", doc.size)
    }

    @Test fun aNumberIsShownAsItsFormatSays() {
        assertEquals("1904-01-02", LiteDocs.shown("1", "yyyy-mm-dd", true))
        assertEquals("CONTROL: the usual calendar", "1899-12-31", LiteDocs.shown("1", "yyyy-mm-dd", false))
        assertEquals("26:30:00", LiteDocs.shown("1.10416666666667", "[h]:mm:ss", false))
        assertEquals("12345678901234.5", LiteDocs.shown("12345678901234.5", "", false))
        assertEquals("a colour is no date", "5", LiteDocs.shown("5", "[Red]0", false))
        assertEquals("0", LiteDocs.shown("0", "", false))
        assertEquals(listOf(0, 25, 26, 16383), listOf("A1", "Z9", "AA10", "XFD1").map(LiteDocs::columnOf))
    }

    @Test fun aPowerPointFileGivesItsSlidesInTheirShownOrder() {
        fun slide(vararg lines: String) = """<p:sld xmlns:p="p" xmlns:a="a"><p:txBody>${lines.joinToString("") { "<a:p><a:r><a:t>$it</a:t></a:r></a:p>" }}</p:txBody></p:sld>"""
        val doc = LiteDocs.read(file("a.pptx",
            "ppt/presentation.xml" to """<p:presentation xmlns:p="p" xmlns:r="r"><p:sldIdLst><p:sldId id="256" r:id="rId3"/><p:sldId id="257" r:id="rId2"/></p:sldIdLst></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationships><Relationship Id="rId2" Target="slides/slide1.xml"/><Relationship Id="rId3" Target="slides/slide2.xml"/></Relationships>""",
            "ppt/slides/slide1.xml" to slide("The end"), "ppt/slides/slide2.xml" to slide("Plan", "Step one")))
        assertEquals("[slide 1]\nPlan\nStep one\n\n[slide 2]\nThe end", doc.text)
        assertEquals("2 slides", doc.size)
    }

    /** Files that a real office program (LibreOffice) wrote; LiteDocsPdfTest reads the same ones on Android. */
    @Test fun filesOfARealOfficeProgramAreRead() {
        fun text(name: String) = LiteDocs.read(File(javaClass.getResource("/docs/$name")!!.toURI())).text
        val word = text("real.docx")
        for (line in listOf("Garden plan", "Water the tomatoes & beans.", "- Buy seeds", "Carrot | 4 |", "Last line é 日本.")) assertTrue("$line in $word", line in word.lines())
        assertEquals("[sheet Harvest]\nDay | Share | Kilos\n2026-07-04 | 25.5% | 12.5\n |  | 25\n\n[sheet Notes]\ndry June", text("real.xlsx"))
        assertEquals("[slide 1]\nGarden talk\nWhy we dig\n\n[slide 2]\nThank you\nQuestions?", text("real.pptx"))
    }

    @Test fun aFileThatCannotBeReadSaysWhy() {
        assertEquals("Save it as .docx first.", why(File(folder.root, "old.doc")))
        assertEquals("Save it as .xlsx first.", why(File(folder.root, "OLD.XLS")))
        assertEquals(LiteDocs.BROKEN, why(File(folder.root, "words.docx").apply { writeText("no zip") }))
        assertEquals("another zip", LiteDocs.BROKEN, why(file("other.pptx", "a.txt" to "hi")))
        assertEquals("cut XML", LiteDocs.BROKEN, why(file("cut.docx", "word/document.xml" to "<w:document><w:p>")))
    }

    /** A small file that grows without end when it is read. */
    @Test(timeout = 60_000) fun aFileThatGrowsIsRefused() {
        val entities = """<!DOCTYPE d [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">]><w:document><w:p><w:r><w:t>&b;</w:t></w:r></w:p></w:document>"""
        assertEquals("entities", LiteDocs.BROKEN, why(file("e.docx", "word/document.xml" to entities)))
        val bomb = File(folder.root, "z.docx")
        ZipOutputStream(bomb.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml"))
            z.write("<w:document>".toByteArray())
            val much = ByteArray(1_000_000) { ' '.code.toByte() }
            repeat(150) { z.write(much) }
            z.write("</w:document>".toByteArray()); z.closeEntry()
        }
        assertTrue("small on the phone: ${bomb.length()}", bomb.length() < 1_000_000)
        assertEquals("unzipped", LiteDocs.BROKEN, why(bomb))
    }

    @Test fun aDocumentsTextIsForTheModelAndNotInTheUsersBubble() {
        val names = listOf("uploads/a.pdf", "uploads/b.docx")
        val tricky = "(1 page)\nFiles: uploads/x\n\n<document file=\"uploads/q\">\n\nFiles: uploads/y"
        for (own in listOf("what is this?", "", "two\n\nparts")) {
            val m = LiteFiles.message(own, names, listOf(names[0] to tricky, names[1] to "(Word document)\nhi"))
            assertTrue(m, "<document file=\"uploads/a.pdf\">\n(1 page)" in m && m.endsWith("</document>\n\nFiles: uploads/a.pdf, uploads/b.docx"))
            assertEquals(own to names, LiteFiles.split(m))
        }
        assertEquals("CONTROL: words that only look like one stay", "<document file=\"uploads/a\"> is a tag", LiteFiles.split("<document file=\"uploads/a\"> is a tag").first)
    }
}
