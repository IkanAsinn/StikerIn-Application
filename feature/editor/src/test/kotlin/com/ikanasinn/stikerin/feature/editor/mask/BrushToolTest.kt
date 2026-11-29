package com.ikanasinn.stikerin.feature.editor.mask

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import org.junit.Test

class BrushToolTest {
    private val hardErase = BrushSettings(BrushMode.Erase, radius = 5f, feather = 0f)

    @Test
    fun erase_hardDab_clearsInsideRadiusOnly() {
        val mask = AlphaMask.opaque(32, 32)
        BrushTool.dab(mask, MaskPoint(16f, 16f), hardErase)
        assertThat(mask[16, 16]).isEqualTo(0)
        assertThat(mask[13, 16]).isEqualTo(0)
        assertThat(mask[16, 23]).isEqualTo(255)
        assertThat(mask[0, 0]).isEqualTo(255)
    }

    @Test
    fun restore_bringsPixelsBack() {
        val mask = AlphaMask(32, 32)
        BrushTool.dab(mask, MaskPoint(10f, 10f), hardErase.copy(mode = BrushMode.Restore))
        assertThat(mask[10, 10]).isEqualTo(255)
        assertThat(mask[25, 25]).isEqualTo(0)
    }

    @Test
    fun feather_makesSoftFalloff() {
        val mask = AlphaMask.opaque(64, 64)
        BrushTool.dab(mask, MaskPoint(32f, 32f), BrushSettings(BrushMode.Erase, radius = 10f, feather = 1f))
        val center = mask[32, 32]
        val mid = mask[37, 32]
        val edge = mask[40, 32]
        assertThat(center).isLessThan(mid)
        assertThat(mid).isLessThan(edge)
        assertThat(edge).isLessThan(255)
        assertThat(mask[45, 32]).isEqualTo(255)
    }

    @Test
    fun overlappingDabs_doNotAccumulate() {
        val once = AlphaMask.opaque(32, 32)
        val twice = AlphaMask.opaque(32, 32)
        val soft = BrushSettings(BrushMode.Erase, radius = 6f, feather = 1f)
        BrushTool.dab(once, MaskPoint(16f, 16f), soft)
        repeat(2) { BrushTool.dab(twice, MaskPoint(16f, 16f), soft) }
        assertThat(twice).isEqualTo(once)
    }

    @Test
    fun line_coversWholeSegment_withoutGaps() {
        val mask = AlphaMask.opaque(100, 20)
        BrushTool.line(mask, MaskPoint(5f, 10f), MaskPoint(95f, 10f), hardErase.copy(radius = 3f))
        for (x in 6..94) assertThat(mask[x, 10]).isEqualTo(0)
        assertThat(mask[50, 18]).isEqualTo(255)
    }

    @Test
    fun dab_nearBorder_staysInBounds() {
        val mask = AlphaMask.opaque(8, 8)
        BrushTool.dab(mask, MaskPoint(-2f, -2f), hardErase)
        BrushTool.dab(mask, MaskPoint(10f, 10f), hardErase)
        assertThat(mask[0, 0]).isEqualTo(0)
        assertThat(mask[7, 7]).isEqualTo(0)
    }
}
