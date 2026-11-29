package com.ikanasinn.stikerin.core.data.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.model.Layer
import kotlin.math.roundToInt

/**
 * Draws single layers in sticker coordinates. Shared by the final render and the editor's
 * live preview, so both look the same. Safe to use from several threads: the cache is
 * synchronized, and each cached [PreparedText] is drawn under its own lock, because the
 * `StaticLayout`s inside reuse internal paint state while drawing.
 */
class LayerPainter(private val typefaces: TypefaceResolver) {
    private data class TextKey(val layer: Layer.Text, val typeface: Typeface)

    /** Recently prepared text, keyed by everything except the layer's transform. */
    private val cache = object : LinkedHashMap<TextKey, PreparedText>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TextKey, PreparedText>?) = size > CACHE_SIZE
    }

    fun prepare(layer: Layer.Text): PreparedText {
        val typeface = typefaces.resolve(layer.fontId)
        val key = TextKey(layer.copy(x = 0f, y = 0f, scale = 1f, rotationDeg = 0f, hidden = false), typeface)
        synchronized(cache) { cache[key] }?.let { return it }
        val prepared = TextPainter.prepare(layer, typeface)
        synchronized(cache) { cache[key] = prepared }
        return prepared
    }

    /**
     * The layer's untransformed area, centered on (0, 0). Image layers need [imageWidth] and
     * [imageHeight] (the image's pixel size).
     */
    fun localBounds(layer: Layer, imageWidth: Int = 0, imageHeight: Int = 0): RectF = when (layer) {
        is Layer.Text -> RectF(prepare(layer).bounds)
        is Layer.Image -> RectF(-imageWidth / 2f, -imageHeight / 2f, imageWidth / 2f, imageHeight / 2f)
    }

    /** Draws [layer] onto a canvas in sticker pixels. [image] is the masked image of an image layer. */
    fun draw(canvas: Canvas, layer: Layer, image: Bitmap?) {
        if (layer.hidden) return
        canvas.save()
        canvas.translate(layer.x, layer.y)
        canvas.rotate(layer.rotationDeg)
        canvas.scale(layer.scale, layer.scale)
        when (layer) {
            is Layer.Text -> prepare(layer).let { text -> synchronized(text) { text.draw(canvas) } }
            is Layer.Image -> if (image != null) {
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
                    alpha = (layer.opacity.coerceIn(0f, 1f) * 255).roundToInt()
                }
                val dst = RectF(-image.width / 2f, -image.height / 2f, image.width / 2f, image.height / 2f)
                canvas.drawBitmap(image, null, dst, paint)
            }
        }
        canvas.restore()
    }

    private companion object {
        const val CACHE_SIZE = 16
    }
}
