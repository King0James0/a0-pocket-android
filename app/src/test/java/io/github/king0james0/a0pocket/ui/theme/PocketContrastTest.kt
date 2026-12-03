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
            val texts = listOf("text" to c.text, "textSecondary" to c.textSecondary,
                "danger" to c.danger, "warning" to c.warning)
            for ((name, surface) in surfaces) {
                if (ratio(c.accent, surface) < 4.5) low += "$accent dark=$dark accent on $name"
                for ((textName, t) in texts)
                    if (ratio(t, surface) < 4.5) low += "dark=$dark $textName on $name"
            }
            if (ratio(c.onAccent, c.accent) < 4.5) low += "$accent dark=$dark onAccent on accent"
            if (ratio(c.goodText, c.goodFill) < 4.5) low += "dark=$dark the On badge"
        }
        assertTrue("below 4.5:1: $low", low.isEmpty())
    }

    /** Stage 9: white text on every file-type chip (the chips are the same in both modes). */
    @Test
    fun fileChipsCarryWhiteTextAtTheBar() {
        val chips = listOf(A0PocketColors.BadgePdf, A0PocketColors.BadgeDoc, A0PocketColors.BadgeSheet, A0PocketColors.BadgeSlides,
            A0PocketColors.BadgeText, A0PocketColors.BadgeCode, A0PocketColors.BadgeImage, A0PocketColors.BadgeAudio,
            A0PocketColors.BadgeVideo, A0PocketColors.BadgeArchive, A0PocketColors.BadgeGeneric)
        val low = chips.filter { ratio(Color.White, it) < 4.5 }
        assertTrue("below 4.5:1: $low", low.isEmpty())
    }

    /**
     * Stage 9: an icon well stands apart from its card in both modes. The bar is Porcelain's own fill on its card
     * (1.16:1 or more), which reads well on the emulator. Graphite's fill alone is 1.06:1, so its outline is the edge.
     */
    @Test
    fun anIconWellStandsApartFromItsCard() {
        val low = mutableListOf<String>()
        for (dark in listOf(false, true)) {
            val c = pocketColors(dark, null)
            val outline = c.wellEdge ?: c.fill
            for ((name, card) in listOf("cardTop" to c.cardTop, "cardBottom" to c.cardBottom))
                if (ratio(outline, card) < 1.15) low += "dark=$dark well on $name"
        }
        assertTrue("below 1.15:1: $low", low.isEmpty())
    }

    /** CONTROL: Graphite's well WITHOUT its edge is below that bar. */
    @Test
    fun aGraphiteWellWithoutItsEdgeIsBelowTheBar() {
        val c = pocketColors(true, null)
        assertTrue(ratio(c.fill, c.cardTop) < 1.15 && ratio(c.fill, c.cardBottom) < 1.15)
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
