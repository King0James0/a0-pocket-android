package io.github.king0james0.a0pocket.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import io.github.king0james0.a0pocket.ui.theme.A0PocketShapes
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme

@Composable
fun CardSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .clip(A0PocketShapes.Card)
            .background(A0PocketColors.Surface)
            .border(1.dp, A0PocketColors.CardBorder, A0PocketShapes.Card)
    ) {
        content()
    }
}

@Preview
@Composable
private fun CardSurfacePreview() {
    A0PocketTheme {
        CardSurface(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Box(modifier = Modifier.padding(16.dp)) {
                Text("Card content — caller provides padding", color = A0PocketColors.TextPrimary)
            }
        }
    }
}
