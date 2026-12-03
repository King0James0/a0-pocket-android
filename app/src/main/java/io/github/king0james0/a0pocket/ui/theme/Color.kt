package io.github.king0james0.a0pocket.ui.theme

import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * Stage 9 (A4b): the old names, read from the ONE design system (PocketTheme). Every screen keeps its
 * names and gets Porcelain or Graphite with the picked accent; no screen types a colour.
 */
object A0PocketColors {
    val Background: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.cardTop
    val SurfaceVariant: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.fill
    val CardBorder: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.edge
    val Divider: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.divider

    val Primary: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.accent
    val OnPrimary: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.onAccent

    val Accent: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.accent
    val Warning: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.warning
    val Error: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.danger
    val Success: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.goodText

    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.text
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.textSecondary
    val TextDisabled: Color @Composable @ReadOnlyComposable get() = LocalPocket.current.textDisabled

    // File-type chips: one set for both modes, each darkened just enough for white text at 4.6:1 (J34b,
    // measured with the WCAG formula; Code, Audio, Video and Generic already passed). Page/fold are the paper.
    val BadgePage = Color(0xFFECEDEF)
    val BadgePageFold = Color(0xFFC7CACE)
    val BadgePdf = Color(0xFFDC3427)
    val BadgeDoc = Color(0xFF2976C8)
    val BadgeSheet = Color(0xFF1C8641)
    val BadgeSlides = Color(0xFFBD5626)
    val BadgeText = Color(0xFF6A7684)
    val BadgeCode = Color(0xFF8E5BD0)
    val BadgeImage = Color(0xFF2F817B)
    val BadgeAudio = Color(0xFFC0497B)
    val BadgeVideo = Color(0xFF4257B2)
    val BadgeArchive = Color(0xFF936E2D)
    val BadgeGeneric = Color(0xFF7A6A55)
}

@Composable
fun a0PocketSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = A0PocketColors.OnPrimary,
    checkedTrackColor = A0PocketColors.Primary,
    checkedBorderColor = A0PocketColors.Primary,
    uncheckedThumbColor = A0PocketColors.TextSecondary,
    uncheckedTrackColor = A0PocketColors.Surface,
    uncheckedBorderColor = A0PocketColors.CardBorder,
    disabledCheckedThumbColor = A0PocketColors.TextDisabled,
    disabledCheckedTrackColor = A0PocketColors.SurfaceVariant,
    disabledUncheckedThumbColor = A0PocketColors.TextDisabled,
    disabledUncheckedTrackColor = A0PocketColors.SurfaceVariant
)
