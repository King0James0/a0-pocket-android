package io.github.king0james0.a0pocket.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Item A4's contrast bar: 4.5:1 for every text and control pair, for every accent in both modes. */
class PocketContrastTest {
    private fun lum(c: Color): Double {
        fun ch(v: Float) = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    private fun ratio(a: Color, b: Color): Double {
        val (x, y) = lum(a) to lum(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    @Test
    fun everyAccentMeetsTheBarOnEverySurfaceInBothModes() {
        val low = mutableListOf<String>()
        for (dark in listOf(false, true)) for (accent in Accent.entries) {
            val c = pocketColors(dark, accent)
            val surfaces = listOf("background" to c.background, "cardTop" to c.cardTop,
                "cardBottom" to c.cardBottom, "fill" to c.fill)
            for ((name, surface) in surfaces) {
                if (ratio(c.accent, surface) < 4.5) low += "$accent dark=$dark accent on $name"
                for ((textName, t) in listOf("text" to c.text, "textSecondary" to c.textSecondary))
                    if (ratio(t, surface) < 4.5) low += "dark=$dark $textName on $name"
            }
            if (ratio(c.onAccent, c.accent) < 4.5) low += "$accent dark=$dark onAccent on accent"
            if (ratio(c.goodText, c.goodFill) < 4.5) low += "dark=$dark the On badge"
        }
        assertTrue("below 4.5:1: $low", low.isEmpty())
    }

    /** CONTROL: the check can fail. Light grey on white is about 2.8:1. */
    @Test
    fun aKnownLowPairIsBelowTheBar() {
        assertTrue(ratio(Color(0xFF999999), Color(0xFFFFFFFF)) < 4.5)
    }

    @Test
    fun noAccentPickedGivesBlueInLightAndAmberInDark() {
        assertTrue(pocketColors(false, null).accent == Accent.Blue.light)
        assertTrue(pocketColors(true, null).accent == Accent.Amber.dark)
    }
}
