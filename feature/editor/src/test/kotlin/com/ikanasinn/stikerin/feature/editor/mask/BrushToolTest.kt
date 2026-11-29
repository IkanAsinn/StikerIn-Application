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

    /** Left half red, right half blue (32x32). */
    private fun twoColors(): IntArray = IntArray(32 * 32) { i -> if (i % 32 < 16) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() }

    @Test
    fun smartEdge_onlyErasesColorsLikeTheStart() {
        val mask = AlphaMask.opaque(32, 32)
        val guide = SmartEdgeGuide.at(twoColors(), 32, 32, MaskPoint(12f, 16f), tolerance = 0.2f)
        // The brush covers both halves, but the stroke started on red.
        BrushTool.dab(mask, MaskPoint(16f, 16f), hardErase.copy(radius = 8f), guide)
        assertThat(mask[12, 16]).isEqualTo(0)
        assertThat(mask[15, 16]).isEqualTo(0)
        assertThat(mask[16, 16]).isEqualTo(255)
        assertThat(mask[20, 16]).isEqualTo(255)
    }

    @Test
    fun smartEdge_fadesOverToleranceBand_insteadOfCuttingHard() {
        val red = 0xFFFF0000.toInt()
        // Distance of this color from red is just above the tolerance, inside the soft band.
        val near = 0xFFC80000.toInt()
        val d = SmartEdgeGuide.colorDistance(red, near)
        val guide = SmartEdgeGuide(IntArray(4) { near }, 2, 2, red, tolerance = d * 0.9f)
        val w = guide.weight(0, 0)
        assertThat(w).isGreaterThan(0f)
        assertThat(w).isLessThan(1f)
        assertThat(SmartEdgeGuide(IntArray(4) { red }, 2, 2, red, 0.1f).weight(1, 1)).isEqualTo(1f)
        assertThat(SmartEdgeGuide(IntArray(4) { 0xFF0000FF.toInt() }, 2, 2, red, 0.1f).weight(1, 1)).isEqualTo(0f)
    }

    @Test
    fun smartEdge_referenceIsAveragedAroundStart_andGuideOfOtherSizeIsIgnored() {
        val pixels = IntArray(9) { 0xFF000000.toInt() }.also { it[4] = 0xFFFFFFFF.toInt() }
        // One white pixel among black: the 3x3 average stays dark, so black is "similar".
        val guide = SmartEdgeGuide.at(pixels, 3, 3, MaskPoint(1f, 1f), tolerance = 0.2f)
        assertThat(guide.weight(0, 0)).isEqualTo(1f)

        val mask = AlphaMask.opaque(32, 32)
        BrushTool.dab(mask, MaskPoint(16f, 16f), hardErase, guide)
        assertThat(mask[16, 16]).isEqualTo(0)
    }
}
