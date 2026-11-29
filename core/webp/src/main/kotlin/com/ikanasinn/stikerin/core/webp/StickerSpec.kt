package com.ikanasinn.stikerin.core.webp

/** WhatsApp format limits that the encoders target. */
object StickerSpec {
    const val STICKER_SIZE_PX = 512
    const val STATIC_MAX_BYTES = 100 * 1024
    const val ANIMATED_MAX_BYTES = 500 * 1024
    const val TRAY_SIZE_PX = 96
    const val TRAY_MAX_BYTES = 50 * 1024
}
