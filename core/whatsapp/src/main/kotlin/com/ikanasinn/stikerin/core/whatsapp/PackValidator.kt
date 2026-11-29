package com.ikanasinn.stikerin.core.whatsapp

/** What the validator needs to know about one image file. */
data class ImageInfo(
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val frameCount: Int = 1,
    val frameDurationsMs: List<Int> = emptyList(),
) {
    val isAnimated: Boolean get() = frameCount > 1
    val totalDurationMs: Int get() = frameDurationsMs.sum()
}

data class StickerCandidate(
    val emojis: List<String>,
    /** null = file missing or unreadable. */
    val image: ImageInfo?,
)

data class PackCandidate(
    val identifier: String,
    val name: String,
    val publisher: String,
    val isAnimated: Boolean,
    /** null = no tray icon file. */
    val tray: ImageInfo?,
    val stickers: List<StickerCandidate>,
)

/** A rule violated by the pack. Sticker [index] is 0-based. */
sealed interface PackIssue {
    data object InvalidIdentifier : PackIssue
    data object NameMissing : PackIssue
    data class NameTooLong(val max: Int) : PackIssue
    data object AuthorMissing : PackIssue
    data class AuthorTooLong(val max: Int) : PackIssue
    data object TrayMissing : PackIssue
    data class TrayTooLarge(val sizeBytes: Long, val limitBytes: Long) : PackIssue
    data class TrayWrongSize(val width: Int, val height: Int) : PackIssue
    data class TooFewStickers(val count: Int, val min: Int) : PackIssue
    data class TooManyStickers(val count: Int, val max: Int) : PackIssue
    data class StickerFileMissing(val index: Int) : PackIssue
    data class StickerTooLarge(val index: Int, val sizeBytes: Long, val limitBytes: Long) : PackIssue
    data class StickerWrongSize(val index: Int, val width: Int, val height: Int) : PackIssue
    data class EmojiCount(val index: Int, val count: Int) : PackIssue
    data class MixedStickerTypes(val index: Int) : PackIssue
    data class FrameTooShort(val index: Int, val durationMs: Int, val minMs: Int) : PackIssue
    data class AnimationTooLong(val index: Int, val durationMs: Int, val maxMs: Int) : PackIssue
}

/**
 * Checks a pack against WhatsApp's rules (see CLAUDE.md and the official sample's
 * StickerPackValidator). Returns every issue found; an empty list means the pack is valid.
 */
object PackValidator {
    const val STICKER_SIZE_PX = 512
    const val STATIC_MAX_BYTES = 100L * 1024
    const val ANIMATED_MAX_BYTES = 500L * 1024
    const val TRAY_SIZE_PX = 96
    const val TRAY_MAX_BYTES = 50L * 1024
    const val MIN_STICKERS = 3
    const val MAX_STICKERS = 30
    const val MIN_EMOJIS = 1
    const val MAX_EMOJIS = 3
    const val MAX_TEXT_LENGTH = 128
    const val MIN_FRAME_DURATION_MS = 8
    const val MAX_ANIMATION_DURATION_MS = 10_000

    /** Same character rule as the sample's checkStringValidity. */
    private val IDENTIFIER_REGEX = Regex("[\\w-.,'\\s]+")

    fun validate(pack: PackCandidate): List<PackIssue> = buildList {
        if (pack.identifier.isEmpty() || pack.identifier.length > MAX_TEXT_LENGTH ||
            !IDENTIFIER_REGEX.matches(pack.identifier)
        ) {
            add(PackIssue.InvalidIdentifier)
        }
        when {
            pack.name.isBlank() -> add(PackIssue.NameMissing)
            pack.name.length > MAX_TEXT_LENGTH -> add(PackIssue.NameTooLong(MAX_TEXT_LENGTH))
        }
        when {
            pack.publisher.isBlank() -> add(PackIssue.AuthorMissing)
            pack.publisher.length > MAX_TEXT_LENGTH -> add(PackIssue.AuthorTooLong(MAX_TEXT_LENGTH))
        }

        val tray = pack.tray
        if (tray == null) {
            add(PackIssue.TrayMissing)
        } else {
            if (tray.sizeBytes > TRAY_MAX_BYTES) add(PackIssue.TrayTooLarge(tray.sizeBytes, TRAY_MAX_BYTES))
            if (tray.width != TRAY_SIZE_PX || tray.height != TRAY_SIZE_PX) {
                add(PackIssue.TrayWrongSize(tray.width, tray.height))
            }
        }

        val count = pack.stickers.size
        if (count < MIN_STICKERS) add(PackIssue.TooFewStickers(count, MIN_STICKERS))
        if (count > MAX_STICKERS) add(PackIssue.TooManyStickers(count, MAX_STICKERS))

        val limit = if (pack.isAnimated) ANIMATED_MAX_BYTES else STATIC_MAX_BYTES
        pack.stickers.forEachIndexed { index, sticker ->
            if (sticker.emojis.size !in MIN_EMOJIS..MAX_EMOJIS) {
                add(PackIssue.EmojiCount(index, sticker.emojis.size))
            }
            val image = sticker.image
            if (image == null) {
                add(PackIssue.StickerFileMissing(index))
                return@forEachIndexed
            }
            if (image.sizeBytes > limit) add(PackIssue.StickerTooLarge(index, image.sizeBytes, limit))
            if (image.width != STICKER_SIZE_PX || image.height != STICKER_SIZE_PX) {
                add(PackIssue.StickerWrongSize(index, image.width, image.height))
            }
            if (image.isAnimated != pack.isAnimated) add(PackIssue.MixedStickerTypes(index))
            if (pack.isAnimated && image.isAnimated) {
                image.frameDurationsMs.firstOrNull { it < MIN_FRAME_DURATION_MS }?.let {
                    add(PackIssue.FrameTooShort(index, it, MIN_FRAME_DURATION_MS))
                }
                if (image.totalDurationMs > MAX_ANIMATION_DURATION_MS) {
                    add(PackIssue.AnimationTooLong(index, image.totalDurationMs, MAX_ANIMATION_DURATION_MS))
                }
            }
        }
    }
}
