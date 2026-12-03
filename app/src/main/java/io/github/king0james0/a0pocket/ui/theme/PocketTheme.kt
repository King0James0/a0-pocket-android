package io.github.king0james0.a0pocket.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * The look James picked (plan DA8, item A4): Porcelain in light mode and Graphite in dark mode, ONE family.
 * The same shapes, type and spacing in both; only these colours differ. Values are the design canvas's
 * (boards Main = Porcelain, Graphite-Core = Graphite).
 */
enum class Accent(val light: Color, val dark: Color) {
    Blue(Color(0xFF2F3FBF), Color(0xFF8EA2FF)),
    Green(Color(0xFF0B6B4F), Color(0xFF8FE7B5)),
    Purple(Color(0xFF7A2E8E), Color(0xFFE3A6F5)),
    Amber(Color(0xFF8A5000), Color(0xFFFFB547));

    companion object {
        /** No accent picked: blue in light mode, amber in dark mode (the original samples). */
        fun default(dark: Boolean) = if (dark) Amber else Blue
    }
}

@Immutable
data class PocketColors(
    val dark: Boolean,
    val background: Color,
    val cardTop: Color,          // a card is a soft vertical gradient: top -> bottom
    val cardBottom: Color,
    val fill: Color,             // chips, tabs, icon wells, progress tracks
    val edge: Color,             // the fine 1 dp border of a card
    val highlight: Color,        // the 1 dp top highlight inside a card
    val shadowNear: Color,       // the tight shadow
    val shadowFar: Color,        // the wide soft shadow
    val text: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val goodFill: Color,
    val goodText: Color,
    val danger: Color,
    val warning: Color,
    val textDisabled: Color,
    val divider: Color,
)

private val Porcelain = PocketColors(
    dark = false,
    background = Color(0xFFF4F2EE), cardTop = Color(0xFFFFFFFF), cardBottom = Color(0xFFFBFAF8),
    fill = Color(0xFFECE9E3), edge = Color(0x0F17181C), highlight = Color(0xFFFFFFFF),
    shadowNear = Color(0x0A17181C), shadowFar = Color(0x1217181C),
    text = Color(0xFF17181C), textSecondary = Color(0xFF50545E),
    accent = Accent.Blue.light, onAccent = Color(0xFFFFFFFF),
    goodFill = Color(0xFFDDF2E6), goodText = Color(0xFF0B5A33),
    danger = Color(0xFFA3231B), warning = Color(0xFF8A5000), textDisabled = Color(0xFF9A9DA4), divider = Color(0xFFE1DDD5),
)

private val Graphite = PocketColors(
    dark = true,
    background = Color(0xFF0E1014), cardTop = Color(0xFF2A2E37), cardBottom = Color(0xFF22262D),
    fill = Color(0xFF262A32), edge = Color(0xFF3D434F), highlight = Color(0x1AFFFFFF),
    shadowNear = Color(0x66000000), shadowFar = Color(0x73000000),
    text = Color(0xFFF2F4F8), textSecondary = Color(0xFFA7AFBD),
    accent = Accent.Amber.dark, onAccent = Color(0xFF14100A),
    goodFill = Color(0xFF123524), goodText = Color(0xFF8FE7B5),
    danger = Color(0xFFFF8A80), warning = Color(0xFFFFB547), textDisabled = Color(0xFF5E6470), divider = Color(0xFF2F343E),
)

fun pocketColors(dark: Boolean, accent: Accent?): PocketColors {
    val base = if (dark) Graphite else Porcelain
    val a = accent ?: Accent.default(dark)
    return base.copy(accent = if (dark) a.dark else a.light)
}

/**
 * The 1 dp edge of an icon well, or null for none. Graphite's fill is within 1.06:1 of its card, so the well takes
 * the edge, as on the design canvas (board Graphite-Core: #262A32 with 1px #3D434F = edge). Porcelain's fill
 * already stands apart (1.16:1 or more), and its canvas wells have no edge.
 */
val PocketColors.wellEdge: Color? get() = if (dark) edge else null

/** Shapes and sizes, the same in both modes. */
object PocketSize {
    val control = 14.dp         // buttons, icon wells, list rows
    val card = 22.dp            // cards and chat bubbles
    val pill = 999.dp
    val touch = 44.dp           // the smallest touch target
    val gutter = 16.dp
    val gap = 12.dp
}

/** Movement rules (item A4, enhancement 5). Off when the phone's "remove animations" is on. */
@Immutable
data class PocketMotion(val reduced: Boolean, val pressScale: Float = 0.97f, val enterMillis: Int = 200)

val LocalPocket = staticCompositionLocalOf { Porcelain }
val LocalPocketMotion = staticCompositionLocalOf { PocketMotion(reduced = false) }

@Composable
fun PocketTheme(accent: Accent? = null, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = pocketColors(dark, accent)
    val context = LocalContext.current
    val motion = remember(context) {
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        PocketMotion(reduced = scale == 0f)
    }
    val scheme = if (dark) {
        darkColorScheme(primary = colors.accent, onPrimary = colors.onAccent, background = colors.background,
            onBackground = colors.text, surface = colors.cardTop, onSurface = colors.text,
            surfaceVariant = colors.fill, onSurfaceVariant = colors.textSecondary, outline = colors.edge)
    } else {
        lightColorScheme(primary = colors.accent, onPrimary = colors.onAccent, background = colors.background,
            onBackground = colors.text, surface = colors.cardTop, onSurface = colors.text,
            surfaceVariant = colors.fill, onSurfaceVariant = colors.textSecondary, outline = colors.edge)
    }
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        var ctx = view.context
        while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
        // Dark status bar icons on Porcelain, light ones on Graphite.
        (ctx as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !dark }
    }
    CompositionLocalProvider(LocalPocket provides colors, LocalPocketMotion provides motion) {
        MaterialTheme(colorScheme = scheme, typography = PocketTypography, content = content)
    }
}
