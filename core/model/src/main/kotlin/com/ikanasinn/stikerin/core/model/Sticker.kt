package com.ikanasinn.stikerin.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Sticker(
    val id: String,
    val packId: String,
    val order: Int,
    val source: StickerSource,
    /** null = keep the original background. */
    val maskPath: String?,
    val keepBackground: Boolean,
    /** Drawing order, bottom to top. */
    val layers: List<Layer>,
    /** 1–3 emoji. */
    val emojis: List<String>,
    /** null = original quality. */
    val effect: QualityEffect?,
    /** Last rendered WebP, or null when not rendered yet. */
    val renderedPath: String?,
)

@Serializable
sealed interface StickerSource {
    @Serializable
    @SerialName("image")
    data class Image(val path: String) : StickerSource

    @Serializable
    @SerialName("gif")
    data class Gif(val path: String, val trimStartMs: Long, val trimEndMs: Long) : StickerSource

    @Serializable
    @SerialName("video")
    data class Video(val path: String, val trimStartMs: Long, val trimEndMs: Long) : StickerSource
}
