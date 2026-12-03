package io.github.king0james0.a0pocket.ui.theme

import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object A0PocketColors {
    val Background = Color(0xFF1B120C)
    val Surface = Color(0xFF1F1812)
    val SurfaceVariant = Color(0xFF281E14)
    val CardBorder = Color(0xFF3A2E1E)
    val Divider = Color(0xFF2F241A)

    val Primary = Color(0xFFFB8C00)
    val OnPrimary = Color(0xFF000000)

    val Accent = Color(0xFFFFD54F)
    val Warning = Color(0xFFFFB74D)
    val Error = Color(0xFFFF5252)
    val Success = Color(0xFF69F0AE)

    val TextPrimary = Color(0xFFE6E8EB)
    val TextSecondary = Color(0xFF8A929C)
    val TextDisabled = Color(0xFF565C65)

    // File-type badge palette — the document chips A0-produced files render as
    // in chat. Page/fold are the light "paper"; the rest are the per-type
    // banner colors. Semantic, not part of the Material surface ramp.
    val BadgePage = Color(0xFFECEDEF)
    val BadgePageFold = Color(0xFFC7CACE)
    val BadgePdf = Color(0xFFE2574C)
    val BadgeDoc = Color(0xFF2B7CD3)
    val BadgeSheet = Color(0xFF1E8E45)
    val BadgeSlides = Color(0xFFD2602A)
    val BadgeText = Color(0xFF6B7785)
    val BadgeCode = Color(0xFF8E5BD0)
    val BadgeImage = Color(0xFF3DA8A0)
    val BadgeAudio = Color(0xFFC0497B)
    val BadgeVideo = Color(0xFF4257B2)
    val BadgeArchive = Color(0xFFB08436)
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