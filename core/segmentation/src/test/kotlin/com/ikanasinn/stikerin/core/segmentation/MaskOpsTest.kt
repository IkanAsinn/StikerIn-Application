package com.ikanasinn.stikerin.core.segmentation

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MaskOpsTest {

    /** A [size]x[size] mask with a solid square of 255 from [from] to [to] (exclusive). */
    private fun square(size: Int, from: Int, to: Int) = AlphaMask(size, size).apply {
        for (y in from until to) for (x in from until to) this[x, y] = 255
    }

    @Test
    fun fromConfidence_mapsZeroToOneOnto0to255_andClamps() {
        val mask = MaskOps.fromConfidence(floatArrayOf(0f, 0.5f, 1f, 1.7f, -0.2f, 0.25f), 3, 2)
        assertThat(mask[0, 0]).isEqualTo(0)
        assertThat(mask[1, 0]).isEqualTo(128)
        assertThat(mask[2, 0]).isEqualTo(255)
        assertThat(mask[0, 1]).isEqualTo(255)
        assertThat(mask[1, 1]).isEqualTo(0)
        assertThat(mask[2, 1]).isEqualTo(64)
    }

    @Test(expected = IllegalArgumentException::class)
    fun fromConfidence_rejectsWrongSize() {
        MaskOps.fromConfidence(FloatArray(5), 3, 2)
    }

    @Test
    fun erode_shrinksKeptAreaByRadius() {
        val eroded = MaskOps.erode(square(10, 2, 8), radius = 1)
        // The old edge pixels are removed, the inner area stays.
        assertThat(eroded[2, 5]).isEqualTo(0)
        assertThat(eroded[7, 5]).isEqualTo(0)
        assertThat(eroded[3, 5]).isEqualTo(255)
        assertThat(eroded[6, 6]).isEqualTo(255)
    }

    @Test
    fun feather_softensEdge_butKeepsFarPixels() {
        val feathered = MaskOps.feather(square(20, 5, 15), radius = 2f)
        assertThat(feathered[10, 10]).isEqualTo(255)
        assertThat(feathered[0, 10]).isEqualTo(0)
        // At the edge, values are now in between (soft), not a hard 0/255 step.
        assertThat(feathered[5, 10]).isIn(1..254)
        assertThat(feathered[4, 10]).isIn(1..254)
        assertThat(feathered[5, 10]).isGreaterThan(feathered[4, 10])
    }

    @Test
    fun zeroRadius_returnsEqualCopy() {
        val mask = square(6, 1, 4)
        val eroded = MaskOps.erode(mask, 0)
        val feathered = MaskOps.feather(mask, 0f)
        assertThat(eroded).isEqualTo(mask)
        assertThat(feathered).isEqualTo(mask)
        assertThat(eroded).isNotSameInstanceAs(mask)
    }

    @Test
    fun refineEdges_pullsEdgeInsideAndFeathers() {
        val refined = MaskOps.refineEdges(square(20, 5, 15))
        // The former hard edge pixel is mostly gone (eroded) and soft.
        assertThat(refined[5, 10]).isLessThan(128)
        assertThat(refined[10, 10]).isEqualTo(255)
        assertThat(refined[0, 0]).isEqualTo(0)
    }

    @Test
    fun alphaMask_opaqueAndCopyBehave() {
        val opaque = AlphaMask.opaque(4, 4)
        assertThat(opaque.isFullyOpaque).isTrue()
        val copy = opaque.copy().also { it[0, 0] = 10 }
        assertThat(copy.isFullyOpaque).isFalse()
        assertThat(opaque.isFullyOpaque).isTrue()
        assertThat(copy[0, 0]).isEqualTo(10)
    }

    @Test
    fun refineEdges_keepsOpaqueMaskOpaque() {
        assertThat(MaskOps.refineEdges(AlphaMask.opaque(12, 9)).isFullyOpaque).isTrue()
    }

    @Test
    fun decontaminateEdges_givesEdgePixelsTheSubjectColor_andKeepsTheRest() {
        // A red subject (x < 4) photographed on white; x = 4 is a half-transparent edge.
        val w = 8
        val h = 3
        val red = 0xFFFF0000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val pinkish = 0xFFFF8080.toInt()
        val pixels = IntArray(w * h) { i ->
            when (i % w) {
                in 0..3 -> red
                4 -> pinkish
                else -> white
            }
        }
        val mask = AlphaMask(w, h).apply {
            for (y in 0 until h) {
                for (x in 0 until w) this[x, y] = if (x < 4) 255 else if (x == 4) 128 else 0
            }
        }

        MaskOps.decontaminateEdges(pixels, mask)

        assertThat(pixels[1 * w + 4]).isEqualTo(red)
        assertThat(pixels[1 * w + 2]).isEqualTo(red)
        // Fully removed pixels are not touched (their alpha hides them anyway).
        assertThat(pixels[1 * w + 6]).isEqualTo(white)
        // Alpha bits of the image itself are kept.
        assertThat(pixels[1 * w + 4] ushr 24).isEqualTo(0xFF)
    }

    @Test
    fun decontaminateEdges_withoutKeptNeighbors_leavesPixel() {
        val pixels = IntArray(9) { 0xFF123456.toInt() }
        val mask = AlphaMask(3, 3).apply { this[1, 1] = 100 }
        MaskOps.decontaminateEdges(pixels, mask, radius = 1)
        assertThat(pixels[4]).isEqualTo(0xFF123456.toInt())
    }
}
