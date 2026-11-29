package com.ikanasinn.stikerin.core.segmentation

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/** Pure mask operations (no Android types), so they are unit-testable on the JVM. */
object MaskOps {
    /** Converts ML Kit foreground confidences (0..1, row-major) to a mask. */
    fun fromConfidence(confidence: FloatArray, width: Int, height: Int): AlphaMask {
        require(confidence.size == width * height) { "Confidence size does not match $width x $height" }
        val alpha = ByteArray(confidence.size) { i -> (confidence[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
        return AlphaMask(width, height, alpha)
    }

    /**
     * Shrinks the kept area by [radius] px (min filter, separable). Pulls the edge inside the
     * subject so no light fringe of the old background stays visible.
     */
    fun erode(mask: AlphaMask, radius: Int): AlphaMask {
        if (radius <= 0) return mask.copy()
        val w = mask.width
        val h = mask.height
        val tmp = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var m = 255
                for (dx in -radius..radius) {
                    val v = mask[(x + dx).coerceIn(0, w - 1), y]
                    if (v < m) m = v
                }
                tmp[y * w + x] = m
            }
        }
        val out = AlphaMask(w, h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var m = 255
                for (dy in -radius..radius) {
                    val v = tmp[(y + dy).coerceIn(0, h - 1) * w + x]
                    if (v < m) m = v
                }
                out[x, y] = m
            }
        }
        return out
    }

    /** Softens edges with a separable Gaussian blur of [radius] px. */
    fun feather(mask: AlphaMask, radius: Float): AlphaMask {
        if (radius <= 0f) return mask.copy()
        val kernel = gaussianKernel(radius)
        val r = kernel.size / 2
        val w = mask.width
        val h = mask.height
        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                for (k in kernel.indices) sum += kernel[k] * mask[(x + k - r).coerceIn(0, w - 1), y]
                tmp[y * w + x] = sum
            }
        }
        val out = AlphaMask(w, h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                for (k in kernel.indices) sum += kernel[k] * tmp[(y + k - r).coerceIn(0, h - 1) * w + x]
                out[x, y] = sum.roundToInt()
            }
        }
        return out
    }

    /**
     * The edge treatment CLAUDE.md requires for every mask: shrink by [EDGE_ERODE_PX], then
     * feather by [EDGE_FEATHER_PX], so there is never a white outline around the subject.
     * Applied at render time, so the stored mask stays exactly what the user painted.
     * A fully opaque mask stays fully opaque (image borders are clamped, not eroded).
     */
    fun refineEdges(mask: AlphaMask): AlphaMask = feather(erode(mask, EDGE_ERODE_PX), EDGE_FEATHER_PX)

    /**
     * Removes the color halo along mask edges. A semi-transparent edge pixel still has the
     * color of the photo there, which is partly the old background (often a light fringe),
     * so its RGB is replaced with the average of the nearby fully kept pixels, within
     * [radius] px. Alpha is not touched; pixels with no kept neighbor are left as they are.
     *
     * @param argb pixels of the image (same size as [mask]), changed in place.
     */
    fun decontaminateEdges(argb: IntArray, mask: AlphaMask, radius: Int = EDGE_COLOR_RADIUS_PX) {
        require(argb.size == mask.width * mask.height) { "Pixels and mask sizes differ" }
        val w = mask.width
        val h = mask.height
        val alpha = mask.alpha
        // Only fully kept pixels are read, and only partial ones are written: no copy needed.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val a = alpha[i].toInt() and 0xFF
                if (a == 0 || a >= SOLID_ALPHA) continue
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (ny in maxOf(0, y - radius)..minOf(h - 1, y + radius)) {
                    for (nx in maxOf(0, x - radius)..minOf(w - 1, x + radius)) {
                        val j = ny * w + nx
                        if ((alpha[j].toInt() and 0xFF) < SOLID_ALPHA) continue
                        val c = argb[j]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        n++
                    }
                }
                if (n > 0) argb[i] = (argb[i] and 0xFF000000.toInt()) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }

    const val EDGE_ERODE_PX = 1
    const val EDGE_FEATHER_PX = 1.5f

    /** How far [decontaminateEdges] looks for subject colors. */
    const val EDGE_COLOR_RADIUS_PX = 3

    /** Mask values at or above this count as fully kept. */
    private const val SOLID_ALPHA = 250

    private fun gaussianKernel(radius: Float): FloatArray {
        val r = ceil(radius).toInt()
        val sigma = (radius / 2f).coerceAtLeast(0.5f)
        val k = FloatArray(2 * r + 1) { i ->
            val d = (i - r).toFloat()
            exp(-(d * d) / (2f * sigma * sigma))
        }
        val total = k.sum()
        for (i in k.indices) k[i] /= total
        return k
    }
}
