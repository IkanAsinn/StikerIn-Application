package com.ikanasinn.stikerin.core.effects

import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Per-pixel colour operations on unpremultiplied ARGB ints (as returned by
 * `Bitmap.getPixels`). Pure Kotlin so they can be tested without Android graphics.
 */
object PixelOps {
    /**
     * Changes saturation like `ColorMatrix.setSaturation(1 + saturation)`:
     * -1 = grey, 0 = unchanged, 2 = three times as saturated. Alpha is kept.
     */
    fun saturate(pixels: IntArray, saturation: Float) {
        if (saturation == 0f) return
        val s = 1f + saturation
        // Rec. 709 luma weights, the same ones ColorMatrix uses.
        val invR = (1f - s) * LUMA_R
        val invG = (1f - s) * LUMA_G
        val invB = (1f - s) * LUMA_B
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val nr = invR * r + invG * g + invB * b + s * r
            val ng = invR * r + invG * g + invB * b + s * g
            val nb = invR * r + invG * g + invB * b + s * b
            pixels[i] = (p and ALPHA) or (clamp(nr) shl 16) or (clamp(ng) shl 8) or clamp(nb)
        }
    }

    /**
     * Adds monochrome grain: every pixel's RGB moves by the same random amount, up to
     * ±[amount] × [MAX_NOISE]. [seed] makes the grain stable, so re-saving gives the same result.
     */
    fun addNoise(pixels: IntArray, amount: Float, seed: Int) {
        if (amount <= 0f) return
        val random = Random(seed)
        val range = amount.coerceIn(0f, 1f) * MAX_NOISE
        for (i in pixels.indices) {
            val p = pixels[i]
            val delta = ((random.nextFloat() * 2f - 1f) * range).roundToInt()
            val r = (((p shr 16) and 0xFF) + delta).coerceIn(0, 255)
            val g = (((p shr 8) and 0xFF) + delta).coerceIn(0, 255)
            val b = ((p and 0xFF) + delta).coerceIn(0, 255)
            pixels[i] = (p and ALPHA) or (r shl 16) or (g shl 8) or b
        }
    }

    /** Splits ARGB [pixels] into an alpha array and opaque RGB pixels (for JPEG, which has no alpha). */
    fun splitAlpha(pixels: IntArray): Pair<ByteArray, IntArray> {
        val alpha = ByteArray(pixels.size) { (pixels[it] ushr 24).toByte() }
        val rgb = IntArray(pixels.size) { pixels[it] or ALPHA }
        return alpha to rgb
    }

    /** The inverse of [splitAlpha]. */
    fun joinAlpha(alpha: ByteArray, rgb: IntArray): IntArray {
        require(alpha.size == rgb.size) { "Alpha and RGB sizes differ" }
        return IntArray(rgb.size) { ((alpha[it].toInt() and 0xFF) shl 24) or (rgb[it] and 0xFFFFFF) }
    }

    private fun clamp(v: Float): Int = v.roundToInt().coerceIn(0, 255)

    private const val ALPHA = 0xFF shl 24
    private const val LUMA_R = 0.213f
    private const val LUMA_G = 0.715f
    private const val LUMA_B = 0.072f

    /** Largest grain step, in 0..255 levels, at noise = 1. */
    const val MAX_NOISE = 96f
}
