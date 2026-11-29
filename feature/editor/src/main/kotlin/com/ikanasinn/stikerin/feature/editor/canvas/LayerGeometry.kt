package com.ikanasinn.stikerin.feature.editor.canvas

import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** An axis-aligned rectangle in a layer's own (untransformed) coordinates. */
data class LocalRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun contains(p: MaskPoint, slop: Float = 0f): Boolean =
        p.x >= left - slop && p.x <= right + slop && p.y >= top - slop && p.y <= bottom + slop
}

/**
 * Geometry of transformed layers, in sticker pixels (0..512). A layer is drawn by
 * translating to (x, y), rotating by rotationDeg, then scaling by scale.
 */
object LayerGeometry {
    const val MIN_SCALE = 0.1f
    const val MAX_SCALE = 10f

    /** How far (sticker px) a layer's center may leave the sticker, so it can still be grabbed. */
    private const val MAX_OUTSIDE = 128f
    private const val STICKER_SIZE = 512f

    /** Maps a sticker point into the layer's own coordinates (centered on 0, unscaled). */
    fun toLocal(layer: Layer, point: MaskPoint): MaskPoint {
        val dx = point.x - layer.x
        val dy = point.y - layer.y
        val rad = -layer.rotationDeg * PI.toFloat() / 180f
        val c = cos(rad)
        val s = sin(rad)
        return MaskPoint((dx * c - dy * s) / layer.scale, (dx * s + dy * c) / layer.scale)
    }

    /** The inverse of [toLocal]. */
    fun toSticker(layer: Layer, local: MaskPoint): MaskPoint {
        val x = local.x * layer.scale
        val y = local.y * layer.scale
        val rad = layer.rotationDeg * PI.toFloat() / 180f
        val c = cos(rad)
        val s = sin(rad)
        return MaskPoint(layer.x + x * c - y * s, layer.y + x * s + y * c)
    }

    /** True when [point] (sticker px) is inside the layer; [slop] is in sticker px. */
    fun hit(layer: Layer, bounds: LocalRect, point: MaskPoint, slop: Float = 0f): Boolean =
        bounds.contains(toLocal(layer, point), slop / layer.scale)

    /** The four corners of [bounds] in sticker pixels, clockwise from top-left. */
    fun corners(layer: Layer, bounds: LocalRect): List<MaskPoint> = listOf(
        MaskPoint(bounds.left, bounds.top),
        MaskPoint(bounds.right, bounds.top),
        MaskPoint(bounds.right, bounds.bottom),
        MaskPoint(bounds.left, bounds.bottom),
    ).map { toSticker(layer, it) }

    /**
     * Applies a gesture step: move by ([dx], [dy]) sticker px, multiply the scale by [zoom] and
     * add [rotationDeg]. Scale and position are clamped so the layer stays usable.
     */
    fun transform(layer: Layer, dx: Float, dy: Float, zoom: Float, rotationDeg: Float): Layer {
        val x = (layer.x + dx).coerceIn(-MAX_OUTSIDE, STICKER_SIZE + MAX_OUTSIDE)
        val y = (layer.y + dy).coerceIn(-MAX_OUTSIDE, STICKER_SIZE + MAX_OUTSIDE)
        val scale = (layer.scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        val rotation = normalizeDegrees(layer.rotationDeg + rotationDeg)
        return when (layer) {
            is Layer.Text -> layer.copy(x = x, y = y, scale = scale, rotationDeg = rotation)
            is Layer.Image -> layer.copy(x = x, y = y, scale = scale, rotationDeg = rotation)
        }
    }

    /** Keeps an angle in -180..180. */
    fun normalizeDegrees(deg: Float): Float {
        var d = deg % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}
