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
    /**
     * Zoom the finished sticker to its content: transparent space around the subject is cut and
     * the subject is enlarged to fill the 512x512 canvas. Static stickers only.
     */
    val autoFit: Boolean = true,
)

@Serializable
sealed interface StickerSource {
    @Serializable
    @SerialName("image")
    data class Image(val path: String) : StickerSource

    /** A GIF or video, rendered frame by frame into an animated sticker. */
    sealed interface Animated : StickerSource {
        val path: String
        val trimStartMs: Long
        val trimEndMs: Long

        /** Frames per second sampled from the source (one of [FPS_CHOICES]). */
        val fps: Int

        /** Where the square sticker sits in the source frame. */
        val crop: CropState

        val trimDurationMs: Long get() = trimEndMs - trimStartMs

        fun withTiming(trimStartMs: Long, trimEndMs: Long, fps: Int): Animated

        companion object {
            val FPS_CHOICES: List<Int> = listOf(10, 15, 20)
            const val DEFAULT_FPS = 15

            /** WhatsApp's limit for animated stickers. */
            const val MAX_DURATION_MS = 10_000L

            /** Default length of a new clip: longer ones rarely fit in 500 KB. */
            const val DEFAULT_DURATION_MS = 4_000L
            const val MIN_DURATION_MS = 200L
        }
    }

    @Serializable
    @SerialName("gif")
    data class Gif(
        override val path: String,
        override val trimStartMs: Long,
        override val trimEndMs: Long,
        override val fps: Int = Animated.DEFAULT_FPS,
        override val crop: CropState = CropState(),
    ) : Animated {
        override fun withTiming(trimStartMs: Long, trimEndMs: Long, fps: Int) =
            copy(trimStartMs = trimStartMs, trimEndMs = trimEndMs, fps = fps)
    }

    @Serializable
    @SerialName("video")
    data class Video(
        override val path: String,
        override val trimStartMs: Long,
        override val trimEndMs: Long,
        override val fps: Int = Animated.DEFAULT_FPS,
        override val crop: CropState = CropState(),
    ) : Animated {
        override fun withTiming(trimStartMs: Long, trimEndMs: Long, fps: Int) =
            copy(trimStartMs = trimStartMs, trimEndMs = trimEndMs, fps = fps)
    }
}
