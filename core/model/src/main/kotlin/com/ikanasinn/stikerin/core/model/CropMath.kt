package com.ikanasinn.stikerin.core.model

import kotlinx.serialization.Serializable

import kotlin.math.max
import kotlin.math.min

/**
 * Crop placement, independent of the viewport size.
 * [zoom] is relative to "fill" (1 = shorter side fills the square). [offsetX]/[offsetY] are the
 * image center relative to the square's center, in square widths.
 */
@Serializable
data class CropState(
    val zoom: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

/** Maps an image pixel p to p * [scale] + ([dx], [dy]) in the output square. */
data class CropTransform(val scale: Float, val dx: Float, val dy: Float)

object CropMath {
    const val MAX_ZOOM = 8f

    /** The zoom at which the whole image fits inside the square. */
    fun fitZoom(srcWidth: Int, srcHeight: Int): Float =
        min(srcWidth, srcHeight).toFloat() / max(srcWidth, srcHeight)

    fun fit(srcWidth: Int, srcHeight: Int) = CropState(zoom = fitZoom(srcWidth, srcHeight))

    fun fill() = CropState()

    fun transform(srcWidth: Int, srcHeight: Int, outSize: Float, crop: CropState): CropTransform {
        val scale = outSize / min(srcWidth, srcHeight) * crop.zoom
        val centerX = outSize / 2f + crop.offsetX * outSize
        val centerY = outSize / 2f + crop.offsetY * outSize
        return CropTransform(scale, centerX - srcWidth * scale / 2f, centerY - srcHeight * scale / 2f)
    }

    /**
     * Applies a pinch/pan gesture. [centroidX]/[centroidY] and [panX]/[panY] are fractions of the
     * square, centroid relative to its center. Zooming keeps the point under the fingers fixed.
     */
    fun applyGesture(
        crop: CropState,
        srcWidth: Int,
        srcHeight: Int,
        centroidX: Float,
        centroidY: Float,
        panX: Float,
        panY: Float,
        zoomChange: Float,
    ): CropState {
        val zoom = (crop.zoom * zoomChange).coerceIn(fitZoom(srcWidth, srcHeight), MAX_ZOOM)
        val factor = zoom / crop.zoom
        val x = (crop.offsetX - centroidX) * factor + centroidX + panX
        val y = (crop.offsetY - centroidY) * factor + centroidY + panY
        val shortSide = min(srcWidth, srcHeight).toFloat()
        val limitX = maxOffset(zoom * srcWidth / shortSide)
        val limitY = maxOffset(zoom * srcHeight / shortSide)
        return CropState(zoom, x.coerceIn(-limitX, limitX), y.coerceIn(-limitY, limitY))
    }

    /**
     * Largest allowed |offset| on one axis, where [extent] is the image size on that axis in
     * square widths. An image larger than the square can be panned until either edge meets the
     * square's edge; a smaller one can move until its center reaches the square's edge.
     */
    fun maxOffset(extent: Float): Float = max(MIN_OFFSET_LIMIT, (extent - 1f) / 2f)

    private const val MIN_OFFSET_LIMIT = 0.5f
}
