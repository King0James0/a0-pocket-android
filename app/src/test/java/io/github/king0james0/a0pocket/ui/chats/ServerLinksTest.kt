package io.github.king0james0.a0pocket.ui.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B4: the files a reply names, as Agent Zero's own web page reads them; plain text stays plain (CONTROL). */
class ServerLinksTest {
    private val reply = """
        The report: [garden-report.pdf](file:///a0/usr/workdir/garden-report.pdf)

        ![The plant](img:///a0/usr/workdir/tomato.png)

        The notes are in /a0/usr/workdir/notes.txt. More: [the guide](https://example.org/watering)
    """.trimIndent()

    @Test
    fun aReplyGivesItsPictureAndItsFiles() {
        val f = ServerLinks.find(reply)
        assertEquals(listOf("/a0/usr/workdir/tomato.png"), f.pictures)
        assertEquals(listOf("/a0/usr/workdir/garden-report.pdf", "/a0/usr/workdir/notes.txt"), f.files)
        assertFalse("the picture's markdown leaves the text", f.text.contains("img://"))
        assertTrue("a file link stays a link in the text", f.text.contains("(file:///a0/usr/workdir/garden-report.pdf)"))
    }

    @Test
    fun plainTextStaysPlain() {                                     // CONTROL
        val text = "Water the soil, not the leaves. Every 2.5 days, or 3/4 of a cup."
        val f = ServerLinks.find(text)
        assertEquals(text, f.text)
        assertTrue(f.pictures.isEmpty())
        assertTrue(f.files.isEmpty())
    }

    @Test
    fun aWebAddressIsNotAFileAndAFolderIsNot() {
        val f = ServerLinks.find("See https://example.org/files/report.pdf and the folder /a0/usr/workdir")
        assertTrue(f.files.isEmpty())
    }

    @Test
    fun aPathInACodeBlockIsNotARow() {
        val f = ServerLinks.find("Run:\n```\ncat /a0/usr/workdir/notes.txt\n```")
        assertTrue(f.files.isEmpty())
    }

    private fun rows(text: String) = ServerLinks.find(text).let { it.pictures + it.files }

    /** L1 (James's phone, 0.3.0): a reply that only talks about `file://` got a file row named "`". */
    @Test
    fun wordsAboutLinksAreNotFiles() {
        assertEquals(emptyList<String>(), rows("A download starts with `file://` and a picture with `img://`."))
        assertEquals(emptyList<String>(), rows("```\nfile:///a0/usr/workdir/x.pdf\nimg:///a0/usr/workdir/x.png\n```"))
        assertEquals(emptyList<String>(), rows("Write file://report or img://picture."))
        val box = "Write this:\n```\n![cat](img:///a0/usr/workdir/cat.png)\n```"
        assertEquals("a picture's markdown in a code box stays as text", box, ServerLinks.find(box).text)
    }

    @Test
    fun realLinksKeepTheirRows() {                                  // CONTROL for wordsAboutLinksAreNotFiles
        assertEquals(listOf("/a0/usr/workdir/cat.png"), ServerLinks.find("![cat](img:///a0/usr/workdir/cat.png)").pictures)
        assertEquals(listOf("/a0/usr/workdir/report.pdf"), rows("It is in `/a0/usr/workdir/report.pdf`."))
        assertEquals(listOf("/a0/usr/workdir/a b.txt"), rows("`file:///a0/usr/workdir/a%20b.txt`"))
        assertEquals(listOf("/a0/usr/workdir/a.tar.gz"), rows("[one](file:///a0/usr/workdir/a.tar.gz) and see notes.txt"))
        assertEquals(listOf("/a0/usr/workdir/r\u00e9sum\u00e9.pdf"), rows("Here: file:///a0/usr/workdir/r\u00e9sum\u00e9.pdf."))
    }

    @Test
    fun anEncodedPathIsReadAsTheFileName() {
        val f = ServerLinks.find("[x](file:///a0/usr/workdir/my%20report.pdf)")
        assertEquals(listOf("/a0/usr/workdir/my report.pdf"), f.files)
        assertEquals("my report.pdf", ServerLinks.name(f.files[0]))
    }

    @Test
    fun aTapGoesToTheWebToTheServerOrIsRefused() {
        assertEquals(ServerLinks.Target.Web("https://example.org"), ServerLinks.target("https://example.org"))
        assertEquals(ServerLinks.Target.File("/a0/usr/workdir/a.pdf"), ServerLinks.target("file:///a0/usr/workdir/a.pdf"))
        assertEquals(ServerLinks.Target.File("/a0/usr/workdir/a.png"), ServerLinks.target("img:///a0/usr/workdir/a.png"))
        assertEquals(ServerLinks.Target.Other, ServerLinks.target("tel:12345"))
    }
}
