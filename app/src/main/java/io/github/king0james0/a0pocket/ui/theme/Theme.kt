package io.github.king0james0.a0pocket.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = A0PocketColors.Primary,
    onPrimary = A0PocketColors.OnPrimary,
    secondary = A0PocketColors.Accent,
    onSecondary = A0PocketColors.OnPrimary,
    tertiary = A0PocketColors.Warning,
    background = A0PocketColors.Background,
    onBackground = A0PocketColors.TextPrimary,
    surface = A0PocketColors.Surface,
    onSurface = A0PocketColors.TextPrimary,
    surfaceVariant = A0PocketColors.SurfaceVariant,
    onSurfaceVariant = A0PocketColors.TextSecondary,
    error = A0PocketColors.Error,
    onError = A0PocketColors.OnPrimary,
    outline = A0PocketColors.CardBorder,
    outlineVariant = A0PocketColors.Divider
)

@Composable
fun A0PocketTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = A0PocketTypography,
        content = content
    )
}
