package com.ikanasinn.stikerin.feature.editor.mask

import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BrushMode { Erase, Restore }

/** A point in mask pixels (the sticker's 512x512 space). */
data class MaskPoint(val x: Float, val y: Float)

/**
 * @property radius brush radius in mask pixels.
 * @property feather 0 = hard edge, 1 = soft from the center out.
 */
data class BrushSettings(
    val mode: BrushMode = BrushMode.Erase,
    val radius: Float = DEFAULT_RADIUS,
    val feather: Float = DEFAULT_FEATHER,
) {
    companion object {
        const val MIN_RADIUS = 4f
        const val MAX_RADIUS = 96f
        const val DEFAULT_RADIUS = 24f
        const val DEFAULT_FEATHER = 0.4f
    }
}

/** Paints on an [AlphaMask] in place. Pure Kotlin so it can be unit-tested. */
object BrushTool {
    /**
     * Paints one round dab. Erase lowers alpha, Restore raises it; using min/max (not
     * accumulation) means overlapping dabs within one stroke never darken or overshoot.
     */
    fun dab(mask: AlphaMask, center: MaskPoint, brush: BrushSettings) {
        val r = brush.radius
        if (r <= 0f) return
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
                val strength = if (d <= hardRadius) 1f else (r - d) / (r - hardRadius)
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
    fun line(mask: AlphaMask, from: MaskPoint, to: MaskPoint, brush: BrushSettings) {
        val distance = hypot(to.x - from.x, to.y - from.y)
        val step = max(1f, brush.radius * SPACING)
        val count = max(1, ceil(distance / step).toInt())
        for (i in 1..count) {
            val t = i.toFloat() / count
            dab(mask, MaskPoint(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t), brush)
        }
    }

    private const val SPACING = 0.25f
}
