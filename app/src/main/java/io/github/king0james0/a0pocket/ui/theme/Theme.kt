package io.github.king0james0.a0pocket.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.config.ConfigManager.ThemeMode

/** Stage 9 (A4b): the app's one theme is PocketTheme (Porcelain light, Graphite dark); A9 picks the mode. */
@Composable
fun A0PocketTheme(content: @Composable () -> Unit) {
    val mode by ConfigManager.themeModeFlow.collectAsStateWithLifecycle()
    val dark = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    PocketTheme(dark = dark, content = content)
}
