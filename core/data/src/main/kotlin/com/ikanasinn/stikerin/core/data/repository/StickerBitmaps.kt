package com.ikanasinn.stikerin.core.data.repository

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.data.render.MaskedImages
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.MaskBitmaps
import java.io.File

/** Reading a sticker's editable parts (source, masks, layer images) and rendering them. */
internal object StickerBitmaps {
    fun loadSource(fileStore: FileStore, packId: String, stickerId: String): Bitmap? =
        decode(fileStore.stickerSourceFile(packId, stickerId))

    fun loadMask(maskPath: String?): AlphaMask? =
        maskPath?.let { decode(File(it)) }?.let(MaskBitmaps::fromBitmap)

    /** Images of the sticker's image layers, by layer id; layers whose file is missing are left out. */
    fun loadLayerImages(layers: List<Layer>): Map<String, LayerImage> =
        layers.filterIsInstance<Layer.Image>().mapNotNull { layer ->
            val bitmap = decode(File(layer.path)) ?: return@mapNotNull null
            val mask = loadMask(layer.maskPath)?.takeIf { it.width == bitmap.width && it.height == bitmap.height }
            layer.id to LayerImage(bitmap, mask)
        }.toMap()

    /** The final sticker image. Mask edges are always shrunk and feathered, from ML Kit or the brush. */
    fun render(
        renderer: StickerRenderer,
        source: Bitmap,
        mask: AlphaMask?,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): Bitmap = renderer.render(
        base = MaskedImages.apply(source, mask),
        layers = layers.filter { it !is Layer.Image || it.id in images },
        images = images.mapValues { it.value.masked() },
        effect = effect,
    )

    private fun decode(file: File): Bitmap? {
        if (!file.isFile) return null
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return BitmapFactory.decodeFile(file.path, options)
    }
}
