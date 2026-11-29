package com.ikanasinn.stikerin.core.whatsapp

import android.graphics.BitmapFactory
import java.io.File
import javax.inject.Inject

/** Reads size and dimensions of a sticker or tray file without decoding pixels. */
class ImageInfoReader @Inject constructor() {
    fun read(file: File): ImageInfo? {
        if (!file.isFile) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        val animated = WebpHeader.isAnimated(file)
        return ImageInfo(
            sizeBytes = file.length(),
            width = options.outWidth,
            height = options.outHeight,
            // Frame details are filled in by the animated pipeline (phase 4).
            frameCount = if (animated) 2 else 1,
        )
    }
}

/** Minimal RIFF/WebP header parsing. */
internal object WebpHeader {
    /** True if the file is an extended WebP (VP8X) with the animation flag set. */
    fun isAnimated(file: File): Boolean {
        val header = ByteArray(21)
        val read = file.inputStream().use { it.read(header) }
        return isAnimated(header.copyOf(read.coerceAtLeast(0)))
    }

    fun isAnimated(header: ByteArray): Boolean {
        if (header.size < 21) return false
        val riff = String(header, 0, 4, Charsets.US_ASCII)
        val webp = String(header, 8, 4, Charsets.US_ASCII)
        val chunk = String(header, 12, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || webp != "WEBP" || chunk != "VP8X") return false
        return header[20].toInt() and ANIMATION_FLAG != 0
    }

    private const val ANIMATION_FLAG = 0x02
}
