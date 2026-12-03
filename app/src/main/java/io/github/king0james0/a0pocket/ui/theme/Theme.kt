package io.github.king0james0.a0pocket.ui.theme

import androidx.compose.runtime.Composable

/** Stage 9 (A4b): the app's one theme is PocketTheme (Porcelain light, Graphite dark); this old name stays for its callers. */
@Composable
fun A0PocketTheme(content: @Composable () -> Unit) = PocketTheme(content = content)
