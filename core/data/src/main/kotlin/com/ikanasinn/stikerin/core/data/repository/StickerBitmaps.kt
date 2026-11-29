package com.ikanasinn.stikerin.core.data.repository

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.MaskBitmaps
import com.ikanasinn.stikerin.core.segmentation.MaskOps
import java.io.File

/** Reading a sticker's editable parts (source + mask) and combining them for a render. */
internal object StickerBitmaps {
    fun loadSource(fileStore: FileStore, packId: String, stickerId: String): Bitmap? =
        decodeMutableSafe(fileStore.stickerSourceFile(packId, stickerId))

    fun loadMask(maskPath: String?): AlphaMask? =
        maskPath?.let { decodeMutableSafe(File(it)) }?.let(MaskBitmaps::fromBitmap)

    /**
     * The image a render starts from: the source with the mask applied (if any). Mask edges
     * are always shrunk and feathered here, whether the mask came from ML Kit or the brush.
     */
    fun composite(source: Bitmap, mask: AlphaMask?): Bitmap =
        if (mask == null || mask.width != source.width || mask.height != source.height) {
            source
        } else {
            MaskBitmaps.applyMask(source, MaskOps.refineEdges(mask))
        }

    private fun decodeMutableSafe(file: File): Bitmap? {
        if (!file.isFile) return null
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return BitmapFactory.decodeFile(file.path, options)
    }
}
