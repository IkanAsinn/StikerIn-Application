package com.ikanasinn.stikerin.core.webp

import android.graphics.Bitmap
import android.os.Build
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/** Encodes a static sticker. */
interface StaticStickerEncoder {
    /** Encodes [bitmap] as a 512x512 WebP no larger than [maxBytes]. */
    fun encode(bitmap: Bitmap, maxBytes: Int = StickerSpec.STATIC_MAX_BYTES): FitResult
}

/** Static WebP via [Bitmap.compress] with a quality loop ([SizeFitter]). */
class StaticWebpEncoder @Inject constructor() : StaticStickerEncoder {
    override fun encode(bitmap: Bitmap, maxBytes: Int): FitResult {
        val square = bitmap.toSquare(StickerSpec.STICKER_SIZE_PX)
        return SizeFitter.fitStatic(maxBytes) { quality -> compress(square, quality) }
    }

    private fun compress(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream(64 * 1024)
        val ok = bitmap.compress(webpLossyFormat(), quality, out)
        check(ok) { "WebP compression failed" }
        return out.toByteArray()
    }

    @Suppress("DEPRECATION")
    private fun webpLossyFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            // Before API 30, WEBP is lossy for any quality below 100.
            Bitmap.CompressFormat.WEBP
        }
}
