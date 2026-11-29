package com.ikanasinn.stikerin.core.model

import kotlinx.serialization.Serializable

@Serializable
data class StickerPack(
    val id: String,
    val name: String,
    val author: String,
    /** WhatsApp: a pack must not mix static and animated stickers. */
    val isAnimated: Boolean,
    /** Absolute path to a 96x96 PNG, or null when not set yet. */
    val trayIconPath: String?,
    /** Bumped on every change so WhatsApp reloads the pack. */
    val version: Int,
)

/** A pack together with its stickers ordered by [Sticker.order]. */
data class PackWithStickers(
    val pack: StickerPack,
    val stickers: List<Sticker>,
)
