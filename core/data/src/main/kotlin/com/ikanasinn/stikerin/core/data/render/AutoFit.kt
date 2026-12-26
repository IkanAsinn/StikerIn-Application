package com.ikanasinn.stikerin.core.data.render

import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min

/**
 * Zooms a finished sticker to its content. WhatsApp stickers are always 512x512, so a small
 * subject (after background removal, or a transparent PNG) would leave most of the canvas empty.
 * The subject's bounding box is centered and enlarged until it nearly fills the canvas.
 *
 * Works in sticker space: [size] x [size] units, whatever the pixel size of the output.
 */
object AutoFit {
    /** Pixels with less alpha than this count as empty, so feathered specks do not widen the box. */
    const val ALPHA_THRESHOLD = 16

    /** Empty share of the canvas kept on each side of the subject. */
    const val MARGIN = 0.04f

    /**
     * A subject that is already this share of the canvas, on its longer side, is left as it is:
     * zooming it by less than about 5% would only cost sharpness.
     */
    const val FILLED = 0.87f

    /** Upper limit of the zoom: a tiny subject would only become a blur. */
    const val MAX_ZOOM = 6f

    /**
     * Zoom by [zoom] around the sticker-space point ([centerX], [centerY]), which moves to the
     * middle of the canvas.
     */
    data class Plan(val zoom: Float, val centerX: Float, val centerY: Float)

    /** The box around every pixel that is not (nearly) transparent; null when there is none. */
    fun contentBounds(pixels: IntArray, width: Int, height: Int): Rect? {
        require(pixels.size >= width * height) { "Expected ${width * height} pixels, got ${pixels.size}" }
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if ((pixels[row + x] ushr 24) < ALPHA_THRESHOLD) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        if (right < 0) return null
        return Rect(left, top, right + 1, bottom + 1)
    }

    /** How to zoom [bounds] in a [size] canvas; null when the sticker should stay as it is. */
    fun plan(bounds: Rect?, size: Int): Plan? {
        if (bounds == null || bounds.isEmpty) return null
        val side = max(bounds.width(), bounds.height()).toFloat()
        if (side >= size * FILLED) return null
        val zoom = min(size * (1f - 2f * MARGIN) / side, MAX_ZOOM)
        return Plan(zoom, (bounds.left + bounds.right) / 2f, (bounds.top + bounds.bottom) / 2f)
    }
}
