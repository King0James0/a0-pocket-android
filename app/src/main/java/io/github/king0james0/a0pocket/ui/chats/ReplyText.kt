package io.github.king0james0.a0pocket.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownText
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes

private val COLUMN = 160.dp       // one table column; a table wider than the bubble scrolls sideways

/** A table node's cells, row by row; the header row first. */
internal fun tableCells(table: ASTNode): List<List<ASTNode>> =
    table.children.filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }
        .map { row -> row.children.filter { it.type == GFMTokenTypes.CELL } }

/**
 * An A0 reply drawn as markdown (GitHub flavour): bold, italic, headings, lists, inline code, code blocks, links and
 * tables. A user's own text stays plain. Table cells wrap instead of cutting the text off, as the library's own table
 * does. Only web links open: a tel:, file: or other link in a reply does nothing.
 */
@Composable
fun ReplyText(text: String) {
    val c = LocalPocket.current
    val t = MaterialTheme.typography
    val bold = t.bodyLarge.copy(fontWeight = FontWeight.Bold)
    val system = LocalUriHandler.current
    val web = remember(system) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (uri.startsWith("https://", ignoreCase = true) || uri.startsWith("http://", ignoreCase = true)) system.openUri(uri)
            }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides web) {
        Markdown(
            content = text,
            colors = markdownColor(text = c.text, codeText = c.text, linkText = c.accent, codeBackground = c.fill,
                dividerColor = c.divider, tableBackground = c.fill),
            typography = markdownTypography(h1 = t.titleLarge, h2 = t.titleMedium, h3 = bold, h4 = bold, h5 = bold, h6 = bold,
                code = t.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                quote = t.bodyLarge.copy(fontStyle = FontStyle.Italic),
                link = t.bodyLarge.copy(textDecoration = TextDecoration.Underline)),
            modifier = Modifier.fillMaxWidth(),
            components = markdownComponents(table = { model ->
                val rows = tableCells(model.node)
                val columns = rows.firstOrNull()?.size ?: 0
                Column(Modifier.clip(RoundedCornerShape(PocketSize.control)).background(c.fill).horizontalScroll(rememberScrollState())) {
                    rows.forEachIndexed { i, row ->
                        Row {
                            row.forEach { cell ->
                                MarkdownText(model.content, cell, if (i == 0) t.bodyMedium.copy(fontWeight = FontWeight.Bold) else t.bodyMedium,
                                    Modifier.width(COLUMN).padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                        if (i == 0) Box(Modifier.width(COLUMN * columns).height(1.dp).background(c.divider))
                    }
                }
            }),
        )
    }
}
