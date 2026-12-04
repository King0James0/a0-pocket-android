package io.github.king0james0.a0pocket.ui.chats

import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Test

/** A reply's table reaches the bubble as rows of cells: the header first, every column kept. */
class ReplyTextTableTest {
    private val reply = """
        The check:

        | # | Aspect | Status | Owner | Note |
        |---|---|---|---|---|
        | 1 | Backup | OK | ops | Finished at 02:14 |
        | 2 | Disk | Warning | ops | 71% used |
    """.trimIndent()

    private fun ASTNode.find(): ASTNode? = if (type == GFMElementTypes.TABLE) this else children.firstNotNullOfOrNull { it.find() }

    @Test
    fun aFiveColumnTableGivesEveryRowAndCell() {
        val table = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(reply).find()!!
        val rows = tableCells(table).map { row -> row.map { it.getTextInNode(reply).trim().toString() } }
        assertEquals(listOf("#", "Aspect", "Status", "Owner", "Note"), rows[0])
        assertEquals(listOf("2", "Disk", "Warning", "ops", "71% used"), rows[2])
        assertEquals(3, rows.size)
    }
}
