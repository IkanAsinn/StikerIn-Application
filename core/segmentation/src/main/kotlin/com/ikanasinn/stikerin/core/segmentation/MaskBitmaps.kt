package com.ikanasinn.stikerin.core.segmentation

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/** Conversions between [AlphaMask] and Android bitmaps. */
object MaskBitmaps {
    /** An ALPHA_8 bitmap with the mask's values; cheap to refresh with [copyInto]. */
    fun toAlphaBitmap(mask: AlphaMask): Bitmap =
        Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ALPHA_8).also { copyInto(mask, it) }

    /** Copies [mask] into an existing ALPHA_8 bitmap of the same size (used per brush frame). */
    fun copyInto(mask: AlphaMask, target: Bitmap) {
        require(target.config == Bitmap.Config.ALPHA_8 && target.width == mask.width && target.height == mask.height)
        if (target.rowBytes == mask.width) {
            target.copyPixelsFromBuffer(ByteBuffer.wrap(mask.alpha))
        } else {
            val row = target.rowBytes
            val padded = ByteArray(row * mask.height)
            for (y in 0 until mask.height) System.arraycopy(mask.alpha, y * mask.width, padded, y * row, mask.width)
            target.copyPixelsFromBuffer(ByteBuffer.wrap(padded))
        }
    }

    /**
     * Returns a new ARGB bitmap: [source] with its alpha multiplied by [mask]. With
     * [decontaminate], edge pixels also lose the old background's color
     * ([MaskOps.decontaminateEdges]); the live editor skips it to stay fast while painting.
     */
    fun applyMask(source: Bitmap, mask: AlphaMask, decontaminate: Boolean = false): Bitmap {
        require(source.width == mask.width && source.height == mask.height) { "Mask and source sizes differ" }
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        if (decontaminate) MaskOps.decontaminateEdges(pixels, mask)
        for (i in pixels.indices) {
            val a = (pixels[i] ushr 24) * (mask.alpha[i].toInt() and 0xFF) / 255
            pixels[i] = (a shl 24) or (pixels[i] and 0xFFFFFF)
        }
        return Bitmap.createBitmap(pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
    }

    /** Lossless PNG of the mask (stored as white with the mask in the alpha channel). */
    fun encodePng(mask: AlphaMask): ByteArray {
        val pixels = IntArray(mask.width * mask.height) { i -> ((mask.alpha[i].toInt() and 0xFF) shl 24) or 0xFFFFFF }
        val bitmap = Bitmap.createBitmap(pixels, mask.width, mask.height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "Mask PNG compression failed" }
        return out.toByteArray()
    }

    /** Reads the alpha channel of [bitmap] as a mask. */
    fun fromBitmap(bitmap: Bitmap): AlphaMask {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return AlphaMask(bitmap.width, bitmap.height, ByteArray(pixels.size) { i -> (pixels[i] ushr 24).toByte() })
    }
}
