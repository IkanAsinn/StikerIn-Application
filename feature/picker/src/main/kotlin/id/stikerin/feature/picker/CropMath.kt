package id.stikerin.feature.picker

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Crop placement, independent of the viewport size.
 * [zoom] is relative to "fill" (1 = shorter side fills the square). [offsetX]/[offsetY] are the
 * image center relative to the square's center, in square widths.
 */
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
        return CropState(zoom, clampOffset(x), clampOffset(y))
    }

    /** Keeps the image center inside the square so the image never leaves it entirely. */
    private fun clampOffset(value: Float): Float =
        if (abs(value) <= MAX_OFFSET) value else MAX_OFFSET * kotlin.math.sign(value)

    private const val MAX_OFFSET = 0.5f
}
