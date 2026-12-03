package io.github.king0james0.a0pocket.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import io.github.king0james0.a0pocket.ui.theme.A0PocketShapes
import io.github.king0james0.a0pocket.ui.theme.A0PocketTheme

@Composable
fun ConfigField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    trailingHelp: (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label, color = A0PocketColors.TextSecondary) },
            singleLine = true,
            modifier = Modifier.weight(1f),
            shape = A0PocketShapes.Field,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = A0PocketColors.TextPrimary,
                unfocusedTextColor = A0PocketColors.TextPrimary,
                focusedBorderColor = A0PocketColors.Primary,
                unfocusedBorderColor = A0PocketColors.CardBorder,
                cursorColor = A0PocketColors.Primary,
                focusedContainerColor = A0PocketColors.Surface,
                unfocusedContainerColor = A0PocketColors.Surface
            )
        )
        if (trailingHelp != null) {
            IconButton(onClick = trailingHelp) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = "Help",
                    tint = A0PocketColors.TextSecondary
                )
            }
        }
    }
}

@Preview
@Composable
private fun ConfigFieldPreview() {
    A0PocketTheme {
        ConfigField(
            label = "Tailnet host",
            value = "https://a0.example.com",
            onChange = {},
            trailingHelp = {}
        )
    }
}
