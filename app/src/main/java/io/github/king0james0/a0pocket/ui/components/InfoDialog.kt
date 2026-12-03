package io.github.king0james0.a0pocket.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme

@Composable
fun InfoDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = A0PocketColors.TextPrimary) },
        text = { Text(body, color = A0PocketColors.TextSecondary) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Got it", color = A0PocketColors.Primary)
            }
        },
        containerColor = A0PocketColors.Surface
    )
}

@Preview
@Composable
private fun InfoDialogPreview() {
    A0PocketTheme {
        InfoDialog(
            title = "Tailnet host",
            body = "The MagicDNS name of your Agent Zero server on the tailnet.",
            onDismiss = {}
        )
    }
}
