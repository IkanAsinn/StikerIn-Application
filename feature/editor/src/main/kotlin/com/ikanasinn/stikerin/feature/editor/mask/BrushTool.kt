package com.ikanasinn.stikerin.feature.editor.mask

import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class BrushMode { Erase, Restore }

/** A point in mask pixels (the sticker's 512x512 space). */
data class MaskPoint(val x: Float, val y: Float)

/**
 * @property radius brush radius in mask pixels.
 * @property feather 0 = hard edge, 1 = soft from the center out.
 * @property smartEdge only change pixels whose color is close to where the stroke started.
 * @property tolerance how different a color may be for smart edge (0..1 of the RGB range).
 */
data class BrushSettings(
    val mode: BrushMode = BrushMode.Erase,
    val radius: Float = DEFAULT_RADIUS,
    val feather: Float = DEFAULT_FEATHER,
    val smartEdge: Boolean = false,
    val tolerance: Float = DEFAULT_TOLERANCE,
) {
    companion object {
        const val MIN_RADIUS = 4f
        const val MAX_RADIUS = 96f
        const val DEFAULT_RADIUS = 24f
        const val DEFAULT_FEATHER = 0.4f
        const val MIN_TOLERANCE = 0.05f
        const val MAX_TOLERANCE = 0.6f
        const val DEFAULT_TOLERANCE = 0.2f
    }
}

/**
 * Smart edge: limits a stroke to pixels of [pixels] (ARGB, same size as the mask) whose color
 * is close to [reference]. The limit fades over a band above [tolerance] instead of cutting
 * hard, so the painted edge follows the subject without jaggies.
 */
class SmartEdgeGuide(
    private val pixels: IntArray,
    val width: Int,
    val height: Int,
    private val reference: Int,
    private val tolerance: Float,
) {
    init {
        require(pixels.size == width * height) { "pixels must be width x height" }
    }

    /** 1 = paint fully, 0 = leave the pixel alone. */
    fun weight(x: Int, y: Int): Float {
        val d = colorDistance(pixels[y * width + x], reference)
        val band = tolerance * SOFT_BAND
        return when {
            d <= tolerance -> 1f
            d >= tolerance + band -> 0f
            else -> 1f - (d - tolerance) / band
        }
    }

    companion object {
        /** Fraction of the tolerance over which the weight fades from 1 to 0. */
        private const val SOFT_BAND = 0.5f
        private const val MAX_DISTANCE = 441.673f // sqrt(3) * 255

        /** A guide whose reference is the average color around [start] (3x3), so one noisy pixel does not decide. */
        fun at(pixels: IntArray, width: Int, height: Int, start: MaskPoint, tolerance: Float): SmartEdgeGuide {
            val cx = start.x.toInt().coerceIn(0, width - 1)
            val cy = start.y.toInt().coerceIn(0, height - 1)
            var r = 0
            var g = 0
            var b = 0
            var n = 0
            for (y in max(0, cy - 1)..min(height - 1, cy + 1)) {
                for (x in max(0, cx - 1)..min(width - 1, cx + 1)) {
                    val c = pixels[y * width + x]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                    n++
                }
            }
            val reference = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            return SmartEdgeGuide(pixels, width, height, reference, tolerance)
        }

        /** Euclidean RGB distance, 0..1. */
        fun colorDistance(a: Int, b: Int): Float {
            val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
            val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
            val db = (a and 0xFF) - (b and 0xFF)
            return sqrt((dr * dr + dg * dg + db * db).toFloat()) / MAX_DISTANCE
        }
    }
}

/** Paints on an [AlphaMask] in place. Pure Kotlin so it can be unit-tested. */
object BrushTool {
    /**
     * Paints one round dab. Erase lowers alpha, Restore raises it; using min/max (not
     * accumulation) means overlapping dabs within one stroke never darken or overshoot.
     */
    fun dab(mask: AlphaMask, center: MaskPoint, brush: BrushSettings, guide: SmartEdgeGuide? = null) {
        val r = brush.radius
        if (r <= 0f) return
        // A guide for another image size cannot say anything about these pixels.
        val smart = guide?.takeIf { it.width == mask.width && it.height == mask.height }
        val hardRadius = r * (1f - brush.feather.coerceIn(0f, 1f))
        val x0 = max(0, floor(center.x - r).toInt())
        val x1 = min(mask.width - 1, ceil(center.x + r).toInt())
        val y0 = max(0, floor(center.y - r).toInt())
        val y1 = min(mask.height - 1, ceil(center.y + r).toInt())
        for (y in y0..y1) {
            for (x in x0..x1) {
                // Distance from the pixel center.
                val d = hypot(x + 0.5f - center.x, y + 0.5f - center.y)
                if (d >= r) continue
                var strength = if (d <= hardRadius) 1f else (r - d) / (r - hardRadius)
                if (smart != null) strength *= smart.weight(x, y)
                if (strength <= 0f) continue
                val target = (255f * strength).roundToInt()
                val current = mask[x, y]
                mask[x, y] = when (brush.mode) {
                    BrushMode.Erase -> min(current, 255 - target)
                    BrushMode.Restore -> max(current, target)
                }
            }
        }
    }

    /** Paints a continuous line of dabs from [from] to [to] (spacing = a quarter radius). */
    fun line(mask: AlphaMask, from: MaskPoint, to: MaskPoint, brush: BrushSettings, guide: SmartEdgeGuide? = null) {
        val distance = hypot(to.x - from.x, to.y - from.y)
        val step = max(1f, brush.radius * SPACING)
        val count = max(1, ceil(distance / step).toInt())
        for (i in 1..count) {
            val t = i.toFloat() / count
            dab(mask, MaskPoint(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t), brush, guide)
        }
    }

    private const val SPACING = 0.25f
}
