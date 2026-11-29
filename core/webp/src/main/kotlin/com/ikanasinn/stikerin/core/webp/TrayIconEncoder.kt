package com.ikanasinn.stikerin.core.webp

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import javax.inject.Inject

interface TrayIconMaker {
    /** Returns a 96x96 PNG, or null if it cannot fit under [StickerSpec.TRAY_MAX_BYTES]. */
    fun encode(bitmap: Bitmap): ByteArray?
}

class TrayIconEncoder @Inject constructor() : TrayIconMaker {
    override fun encode(bitmap: Bitmap): ByteArray? {
        val square = bitmap.toSquare(StickerSpec.TRAY_SIZE_PX)
        val out = ByteArrayOutputStream(16 * 1024)
        check(square.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG compression failed" }
        // 96x96 RGBA is ~36 KB uncompressed, so PNG practically always fits.
        return out.toByteArray().takeIf { it.size <= StickerSpec.TRAY_MAX_BYTES }
    }
}
