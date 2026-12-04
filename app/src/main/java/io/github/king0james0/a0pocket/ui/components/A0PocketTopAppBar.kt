package io.github.king0james0.a0pocket.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun A0PocketTopAppBar(
    title: String,
    onBack: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    TopAppBar(
        // one line: a long chat name ends in "..." and leaves room for the open chat's 5 buttons
        title = { Text(title, color = A0PocketColors.TextPrimary, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        navigationIcon = {
            when {
                onBack != null -> IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = A0PocketColors.TextPrimary
                    )
                }
                onMenu != null -> IconButton(onClick = onMenu) {
                    Icon(
                        imageVector = Icons.Outlined.Menu,
                        contentDescription = "Open chats",
                        tint = A0PocketColors.TextPrimary
                    )
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = A0PocketColors.Background,
            titleContentColor = A0PocketColors.TextPrimary,
            navigationIconContentColor = A0PocketColors.TextPrimary,
            actionIconContentColor = A0PocketColors.TextPrimary
        )
    )
}

@Preview
@Composable
private fun TopAppBarPreview() {
    A0PocketTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            A0PocketTopAppBar(title = "Approvals", onBack = {})
        }
    }
}
