package com.ikanasinn.stikerin.core.effects

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PixelOpsTest {
    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun IntArray.channels(i: Int) = listOf((this[i] ushr 24), (this[i] shr 16) and 255, (this[i] shr 8) and 255, this[i] and 255)

    @Test
    fun saturate_zero_changesNothing() {
        val pixels = intArrayOf(argb(255, 200, 30, 90), argb(10, 1, 2, 3))
        val before = pixels.copyOf()
        PixelOps.saturate(pixels, 0f)
        assertThat(pixels).isEqualTo(before)
    }

    @Test
    fun saturate_minusOne_isGrey_andKeepsAlpha() {
        val pixels = intArrayOf(argb(128, 200, 30, 90))
        PixelOps.saturate(pixels, -1f)
        val (a, r, g, b) = pixels.channels(0)
        assertThat(a).isEqualTo(128)
        assertThat(r).isEqualTo(g)
        assertThat(g).isEqualTo(b)
    }

    @Test
    fun saturate_positive_spreadsChannels_andClamps() {
        val pixels = intArrayOf(argb(255, 180, 100, 90))
        PixelOps.saturate(pixels, 2f)
        val (_, r, g, b) = pixels.channels(0)
        assertThat(r - g).isGreaterThan(80)
        assertThat(r).isAtMost(255)
        assertThat(b).isAtLeast(0)
    }

    @Test
    fun noise_isDeterministic_bounded_andMonochrome() {
        val base = IntArray(1000) { argb(200, 128, 128, 128) }
        val a = base.copyOf().also { PixelOps.addNoise(it, 0.5f, seed = 7) }
        val b = base.copyOf().also { PixelOps.addNoise(it, 0.5f, seed = 7) }
        assertThat(a).isEqualTo(b)
        assertThat(a).isNotEqualTo(base)
        for (i in a.indices) {
            val (alpha, r, g, bl) = a.channels(i)
            assertThat(alpha).isEqualTo(200)
            assertThat(r).isEqualTo(g)
            assertThat(g).isEqualTo(bl)
            assertThat(kotlin.math.abs(r - 128)).isAtMost((0.5f * PixelOps.MAX_NOISE).toInt() + 1)
        }
    }

    @Test
    fun noise_zero_changesNothing() {
        val pixels = IntArray(10) { argb(255, 50, 60, 70) }
        val before = pixels.copyOf()
        PixelOps.addNoise(pixels, 0f, seed = 1)
        assertThat(pixels).isEqualTo(before)
    }

    @Test
    fun splitAndJoin_roundTrip() {
        val pixels = intArrayOf(argb(0, 9, 8, 7), argb(77, 1, 2, 3), argb(255, 4, 5, 6))
        val (alpha, rgb) = PixelOps.splitAlpha(pixels)
        assertThat(rgb.all { it ushr 24 == 255 }).isTrue()
        assertThat(PixelOps.joinAlpha(alpha, rgb)).isEqualTo(pixels)
    }

    @Test
    fun fillTransparent_usesAverageOfVisiblePixels() {
        val pixels = intArrayOf(argb(0, 0, 0, 0), argb(255, 200, 100, 0), argb(255, 100, 100, 200), argb(0, 0, 0, 0))
        val (alpha, rgb) = PixelOps.splitAlpha(pixels)

        PixelOps.fillTransparent(alpha, rgb)

        assertThat(rgb[0]).isEqualTo(argb(255, 150, 100, 100))
        assertThat(rgb[3]).isEqualTo(argb(255, 150, 100, 100))
        assertThat(rgb[1]).isEqualTo(argb(255, 200, 100, 0))
    }

    @Test
    fun fillTransparent_allTransparent_changesNothing() {
        val (alpha, rgb) = PixelOps.splitAlpha(IntArray(4))
        val before = rgb.copyOf()
        PixelOps.fillTransparent(alpha, rgb)
        assertThat(rgb).isEqualTo(before)
    }
}
