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
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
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
import com.mikepenz.markdown.model.markdownAnimations
import com.mikepenz.markdown.model.markdownAnnotator
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import kotlinx.coroutines.launch
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes

private val COLUMN = 160.dp       // one table column; a table wider than the bubble scrolls sideways

/** A table node's cells, row by row; the header row first. */
internal fun tableCells(table: ASTNode): List<List<ASTNode>> =
    table.children.filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }
        .map { row -> row.children.filter { it.type == GFMTokenTypes.CELL } }

/**
 * R7: the GFM parser reads `$45,098 ... $1,477.24` as a maths formula, and the renderer draws no formula and no lone `$`,
 * so prices vanished (James's phone, 2026-12-21). A formula and a `$` are drawn as the text they are.
 */
internal fun dollarText(content: String, node: ASTNode): String? =
    if (node.type == GFMElementTypes.INLINE_MATH || node.type == GFMTokenTypes.DOLLAR) node.getTextInNode(content).toString() else null

/**
 * An A0 reply drawn as markdown (GitHub flavour): bold, italic, headings, lists, inline code, code blocks, links and
 * tables. A user's own text stays plain. Table cells wrap instead of cutting the text off, as the library's own table
 * does. A tap on a link (B4): a web link opens the browser; a `file://` or `img://` link downloads the file from
 * Agent Zero (`files_get`) and opens it in the phone's app; any other link says it cannot open. A tap never does nothing.
 * In an A0 Lite chat the file is the phone's own (P3): a picture opens here, any other file in the phone's app.
 */
@Composable
fun ReplyText(text: String) {
    val c = LocalPocket.current
    val t = MaterialTheme.typography
    val bold = t.bodyLarge.copy(fontWeight = FontWeight.Bold)
    val system = LocalUriHandler.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picture by remember { mutableStateOf<android.graphics.Bitmap?>(null) }          // P3: a linked picture of A0 Lite, full screen
    picture?.let { PictureViewer(it) { picture = null } }
    val web = remember(system, context, scope) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val say = { s: String -> Toast.makeText(context, s, Toast.LENGTH_LONG).show() }
                val lite = ConfigManager.liteMode
                when (val target = ServerLinks.target(uri, lite)) {
                    is ServerLinks.Target.Web -> system.openUri(target.url)
                    is ServerLinks.Target.File -> {
                        if (!lite) say("Downloading ${ServerLinks.name(target.path)}…")
                        scope.launch {
                            runCatching { ChatsHub.fetchServerFile(context, target.path) }
                                .mapCatching { if (lite && ServerLinks.isPicture(it.name)) picture = decodePicture(context, it) else ChatsHub.open(context, it) }
                                .onFailure { say(it.message ?: "This file cannot be downloaded.") }
                        }
                    }
                    ServerLinks.Target.Other -> say("This link cannot be opened on the phone: $uri")
                }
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
            // the library slides the text to its new size: with a reply that grows, that drew the screen for every frame
            animations = markdownAnimations(animateTextSize = { this }),
            annotator = markdownAnnotator { content, node -> dollarText(content, node)?.let { append(it); true } ?: false },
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
