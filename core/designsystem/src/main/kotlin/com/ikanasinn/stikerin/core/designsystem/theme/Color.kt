package com.ikanasinn.stikerin.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Design tokens from CLAUDE.md. Neutral UI, black accent, green only for WhatsApp. */
object StikerinPalette {
    val White = Color(0xFFFFFFFF)
    val Zinc50 = Color(0xFFFAFAFA)
    val Zinc100 = Color(0xFFF4F4F5)
    val Zinc200 = Color(0xFFE4E4E7)
    val Zinc300 = Color(0xFFD4D4D8)
    val Zinc400 = Color(0xFFA1A1AA)
    val Zinc600 = Color(0xFF52525B)
    val Zinc700 = Color(0xFF3F3F46)
    val Zinc800 = Color(0xFF27272A)
    val Zinc900 = Color(0xFF18181B)
    val Zinc950 = Color(0xFF09090B)
    val WhatsAppGreen = Color(0xFF1F9D55)
    val WhatsAppBadgeText = Color(0xFF166C3B)
    val WhatsAppBadgeBg = Color(0xFFE5F6EC)
    val Error = Color(0xFFB91C1C)
    val ErrorDark = Color(0xFFF87171)
}

/** Colors outside the Material scheme. */
@Immutable
data class StikerinExtraColors(
    val whatsApp: Color,
    val onWhatsApp: Color,
    val whatsAppBadge: Color,
    val onWhatsAppBadge: Color,
    val checkerLight: Color,
    val checkerDark: Color,
)

internal val LightExtraColors = StikerinExtraColors(
    whatsApp = StikerinPalette.WhatsAppGreen,
    // Dark text: white on #1F9D55 is only 3.5:1, #18181B reaches 5.1:1 (CLAUDE.md: ≥ 4.5:1).
    onWhatsApp = StikerinPalette.Zinc900,
    whatsAppBadge = StikerinPalette.WhatsAppBadgeBg,
    onWhatsAppBadge = StikerinPalette.WhatsAppBadgeText,
    checkerLight = StikerinPalette.White,
    checkerDark = StikerinPalette.Zinc200,
)

internal val DarkExtraColors = StikerinExtraColors(
    whatsApp = StikerinPalette.WhatsAppGreen,
    // Dark text: white on #1F9D55 is only 3.5:1, #18181B reaches 5.1:1 (CLAUDE.md: ≥ 4.5:1).
    onWhatsApp = StikerinPalette.Zinc900,
    whatsAppBadge = Color(0xFF14321F),
    onWhatsAppBadge = Color(0xFF86EFAC),
    checkerLight = StikerinPalette.Zinc800,
    checkerDark = StikerinPalette.Zinc700,
)

val LocalStikerinExtraColors = staticCompositionLocalOf { LightExtraColors }
