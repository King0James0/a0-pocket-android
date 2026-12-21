package io.github.king0james0.a0pocket.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.LocalPocketMotion
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import io.github.king0james0.a0pocket.ui.theme.wellEdge

/**
 * A card with depth and light (item A4, enhancement 2): two layered shadows (near + far), a soft vertical
 * gradient, a fine edge and a 1 dp top highlight. No flat grey box.
 */
@Composable
fun PocketCard(modifier: Modifier = Modifier, radius: Dp = PocketSize.card, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalPocket.current
    val shape = RoundedCornerShape(radius)
    Column(
        modifier
            .shadow(16.dp, shape, ambientColor = c.shadowFar, spotColor = c.shadowFar)
            .shadow(2.dp, shape, ambientColor = c.shadowNear, spotColor = c.shadowNear)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(c.cardTop, c.cardBottom)))
            .border(1.dp, c.edge, shape)
            .drawWithContent {
                drawContent()
                val r = radius.toPx()
                drawLine(c.highlight, Offset(r, 1f), Offset(size.width - r, 1f), strokeWidth = 1.dp.toPx())
            }
            .padding(PocketSize.gutter),
        content = content,
    )
}

/** Scales to 0.97 while pressed and springs back (enhancement 5); no movement when animations are off. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val motion = LocalPocketMotion.current
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !motion.reduced) motion.pressScale else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
fun PocketButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, quiet: Boolean = false) {
    val c = LocalPocket.current
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = source,
        shape = RoundedCornerShape(PocketSize.control),
        colors = if (quiet) ButtonDefaults.buttonColors(containerColor = c.fill, contentColor = c.accent)
        else ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
        // A quiet button is the fill colour, so in Graphite it takes the icon well's edge to stand apart from its card.
        border = if (quiet) c.wellEdge?.let { BorderStroke(1.dp, it) } else null,
        // the 8 dp only shows when a long label wraps at a large font size (section 6): one line stays the 44 dp touch height
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        modifier = modifier.defaultMinSize(minHeight = PocketSize.touch).pressScale(source),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

/** The 44 dp icon well of a list row: the fill colour, the icon in the accent, and in Graphite the 1 dp edge. */
@Composable
fun IconWell(content: @Composable () -> Unit) {
    val c = LocalPocket.current
    val shape = RoundedCornerShape(PocketSize.control)
    Box(
        Modifier.size(PocketSize.touch).clip(shape).background(c.fill)
            .then(c.wellEdge?.let { Modifier.border(1.dp, it, shape) } ?: Modifier),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A list screen's large title (enhancement 4). Its shrink into the bar on scroll comes with the list screens (A4b). */
@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.displaySmall, color = LocalPocket.current.text,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp))
}
