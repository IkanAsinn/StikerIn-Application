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
    /** Set only for packs whose WhatsApp identifier is not their [id]; see [whatsAppId]. */
    val whatsAppIdentifier: String? = null,
) {
    /** The identifier WhatsApp knows this pack by. */
    val whatsAppId: String get() = whatsAppIdentifier ?: id
}

/** A pack together with its stickers ordered by [Sticker.order]. */
data class PackWithStickers(
    val pack: StickerPack,
    val stickers: List<Sticker>,
)
