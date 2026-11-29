package com.ikanasinn.stikerin.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** CLAUDE.md: text contrast must be at least 4.5:1. */
class ColorContrastTest {

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    @Test
    fun whatsAppButtonContent_meetsMinimumContrast() {
        for (colors in listOf(LightExtraColors, DarkExtraColors)) {
            assertThat(contrast(colors.onWhatsApp, colors.whatsApp)).isAtLeast(MIN_CONTRAST)
        }
    }

    @Test
    fun whatsAppBadge_meetsMinimumContrast() {
        for (colors in listOf(LightExtraColors, DarkExtraColors)) {
            assertThat(contrast(colors.onWhatsAppBadge, colors.whatsAppBadge)).isAtLeast(MIN_CONTRAST)
        }
    }

    @Test
    fun whatsAppGreen_isUnchanged() {
        assertThat(LightExtraColors.whatsApp).isEqualTo(Color(0xFF1F9D55))
        assertThat(DarkExtraColors.whatsApp).isEqualTo(Color(0xFF1F9D55))
    }

    private companion object {
        const val MIN_CONTRAST = 4.5
    }
}
