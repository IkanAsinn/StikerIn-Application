package com.ikanasinn.stikerin.core.data.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.ikanasinn.stikerin.core.effects.QualityEffects
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.MaskBitmaps
import com.ikanasinn.stikerin.core.segmentation.MaskOps
import javax.inject.Inject

/** An image layer's pixels for rendering, before its mask is applied. */
class LayerImage(val bitmap: Bitmap, val mask: AlphaMask?) {
    /** The image with its (edge-refined) mask applied. */
    fun masked(): Bitmap = MaskedImages.apply(bitmap, mask)
}

object MaskedImages {
    /**
     * [source] with [mask] applied. Mask edges are always shrunk and feathered, and edge pixels
     * take the subject's color instead of the old background's, so there is no white fringe.
     */
    fun apply(source: Bitmap, mask: AlphaMask?): Bitmap =
        if (mask == null || mask.width != source.width || mask.height != source.height) {
            source
        } else {
            MaskBitmaps.applyMask(source, MaskOps.refineEdges(mask), decontaminate = true)
        }
}

/**
 * Renders a sticker: base image (source + mask) → image and text layers, bottom to top →
 * quality effect. With [QualityEffect.keepTextSharp], text layers are drawn after the effect
 * (and therefore above every image layer).
 */
class StickerRenderer @Inject constructor(typefaces: TypefaceResolver) {
    val painter = LayerPainter(typefaces)

    /**
     * @param base the source with its mask already applied, drawn to fill the sticker.
     * @param images masked pixels of image layers, by layer id.
     */
    fun render(
        base: Bitmap,
        layers: List<Layer>,
        images: Map<String, Bitmap>,
        effect: QualityEffect?,
        size: Int = STICKER_SIZE,
    ): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = size.toFloat() / STICKER_SIZE
        canvas.drawBitmap(base, null, Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
        val activeEffect = effect?.takeUnless(QualityEffects::isIdentity)
        val sharpText = activeEffect?.keepTextSharp == true
        canvas.scale(scale, scale)
        layers.forEach { layer ->
            if (!(sharpText && layer is Layer.Text)) painter.draw(canvas, layer, images[layer.id])
        }
        if (activeEffect == null) return out

        val processed = QualityEffects.apply(out, activeEffect).copy(Bitmap.Config.ARGB_8888, true)
        if (sharpText) {
            val top = Canvas(processed)
            top.scale(scale, scale)
            layers.filterIsInstance<Layer.Text>().forEach { painter.draw(top, it, null) }
        }
        return processed
    }

    /**
     * Renders from the editable parts: [source] with [mask] (edges refined), then [layers] with
     * the pixels in [images] (image layers missing there are skipped), then [effect].
     */
    fun renderSticker(
        source: Bitmap,
        mask: AlphaMask?,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): Bitmap = render(
        base = MaskedImages.apply(source, mask),
        layers = layers.filter { it !is Layer.Image || it.id in images },
        images = images.mapValues { it.value.masked() },
        effect = effect,
    )

    companion object {
        const val STICKER_SIZE = 512
    }
}
