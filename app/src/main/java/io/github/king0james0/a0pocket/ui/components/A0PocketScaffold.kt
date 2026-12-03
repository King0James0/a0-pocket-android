package io.github.king0james0.a0pocket.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme

@Composable
fun A0PocketScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        topBar = {
            A0PocketTopAppBar(
                title = title,
                onBack = onBack,
                onMenu = onMenu,
                actions = actions
            )
        },
        containerColor = A0PocketColors.Background
    ) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(A0PocketColors.Background)
                .padding(inner)
        ) {
            content(PaddingValues(horizontal = 16.dp, vertical = 8.dp))
        }
    }
}

@Preview
@Composable
private fun ScaffoldPreview() {
    A0PocketTheme {
        A0PocketScaffold(title = "Approvals", onBack = {}) { pad ->
            Box(modifier = Modifier.padding(pad)) {
                Text("Screen body", color = A0PocketColors.TextPrimary)
            }
        }
    }
}
