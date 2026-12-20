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
     * @param autoFit zoom everything (base, layers and effect) to the sticker's content, see [AutoFit].
     */
    fun render(
        base: Bitmap,
        layers: List<Layer>,
        images: Map<String, Bitmap>,
        effect: QualityEffect?,
        size: Int = STICKER_SIZE,
        autoFit: Boolean = false,
    ): Bitmap = renderDetailed(base, layers, images, effect, size, autoFit).bitmap

    /** A rendered sticker, and whether [autoFit] actually zoomed it. */
    class FittedRender(val bitmap: Bitmap, val zoomed: Boolean)

    private fun renderDetailed(
        base: Bitmap,
        layers: List<Layer>,
        images: Map<String, Bitmap>,
        effect: QualityEffect?,
        size: Int,
        autoFit: Boolean,
    ): FittedRender {
        val activeEffect = effect?.takeUnless(QualityEffects::isIdentity)
        val sharpText = activeEffect?.keepTextSharp == true
        val plan = if (autoFit) AutoFit.plan(contentBounds(base, layers, images), STICKER_SIZE) else null

        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.enterStickerSpace(size, plan)
        canvas.drawBitmap(base, null, Rect(0, 0, STICKER_SIZE, STICKER_SIZE), Paint(Paint.FILTER_BITMAP_FLAG))
        layers.forEach { layer ->
            if (!(sharpText && layer is Layer.Text)) painter.draw(canvas, layer, images[layer.id])
        }
        if (activeEffect == null) return FittedRender(out, plan != null)

        val processed = QualityEffects.apply(out, activeEffect).copy(Bitmap.Config.ARGB_8888, true)
        if (sharpText) {
            val top = Canvas(processed)
            top.enterStickerSpace(size, plan)
            layers.filterIsInstance<Layer.Text>().forEach { painter.draw(top, it, null) }
        }
        return FittedRender(processed, plan != null)
    }

    /** The box around everything the sticker draws, before any effect; null when it is empty. */
    private fun contentBounds(base: Bitmap, layers: List<Layer>, images: Map<String, Bitmap>): Rect? {
        val probe = Bitmap.createBitmap(STICKER_SIZE, STICKER_SIZE, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(probe)
            canvas.drawBitmap(base, null, Rect(0, 0, STICKER_SIZE, STICKER_SIZE), Paint(Paint.FILTER_BITMAP_FLAG))
            layers.forEach { painter.draw(canvas, it, images[it.id]) }
            val pixels = IntArray(STICKER_SIZE * STICKER_SIZE)
            probe.getPixels(pixels, 0, STICKER_SIZE, 0, 0, STICKER_SIZE, STICKER_SIZE)
            return AutoFit.contentBounds(pixels, STICKER_SIZE, STICKER_SIZE)
        } finally {
            probe.recycle()
        }
    }

    /** Draws in sticker space (512 units wide), zoomed by [plan] when there is one. */
    private fun Canvas.enterStickerSpace(size: Int, plan: AutoFit.Plan?) {
        val pixelsPerUnit = size.toFloat() / STICKER_SIZE
        scale(pixelsPerUnit, pixelsPerUnit)
        if (plan != null) {
            translate(STICKER_SIZE / 2f, STICKER_SIZE / 2f)
            scale(plan.zoom, plan.zoom)
            translate(-plan.centerX, -plan.centerY)
        }
    }

    /**
     * Renders from the editable parts: [source] with [mask] (edges refined), then [layers] with
     * the pixels in [images] (image layers missing there are skipped), then [effect]. With [autoFit]
     * the result is zoomed to the sticker's content.
     */
    fun renderSticker(
        source: Bitmap,
        mask: AlphaMask?,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
        autoFit: Boolean = false,
    ): Bitmap = renderStickerDetailed(source, mask, layers, images, effect, autoFit).bitmap

    /** Like [renderSticker], and also says whether the sticker was zoomed to its content. */
    fun renderStickerDetailed(
        source: Bitmap,
        mask: AlphaMask?,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
        autoFit: Boolean,
    ): FittedRender = renderDetailed(
        base = MaskedImages.apply(source, mask),
        layers = layers.filter { it !is Layer.Image || it.id in images },
        images = images.mapValues { it.value.masked() },
        effect = effect,
        size = STICKER_SIZE,
        autoFit = autoFit,
    )

    companion object {
        const val STICKER_SIZE = 512
    }
}
