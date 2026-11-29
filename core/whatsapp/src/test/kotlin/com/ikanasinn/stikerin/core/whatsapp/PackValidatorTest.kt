package com.ikanasinn.stikerin.core.whatsapp

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PackValidatorTest {

    private val staticSticker = StickerCandidate(
        emojis = listOf("😀"),
        image = ImageInfo(sizeBytes = 40_000, width = 512, height = 512),
    )

    private fun pack(
        stickers: List<StickerCandidate> = List(3) { staticSticker },
        tray: ImageInfo? = ImageInfo(sizeBytes = 8_000, width = 96, height = 96),
        isAnimated: Boolean = false,
        name: String = "Kucing Kos",
        publisher: String = "Saya",
        identifier: String = "3f1c2b9e-8a7d-4c61-9e2f-1b0d5a6c7e8f",
    ) = PackCandidate(identifier, name, publisher, isAnimated, tray, stickers)

    @Test
    fun validStaticPack_hasNoIssues() {
        assertThat(PackValidator.validate(pack())).isEmpty()
    }

    @Test
    fun stickerCount_boundaries() {
        assertThat(PackValidator.validate(pack(stickers = List(2) { staticSticker })))
            .containsExactly(PackIssue.TooFewStickers(2, 3))
        assertThat(PackValidator.validate(pack(stickers = List(30) { staticSticker }))).isEmpty()
        assertThat(PackValidator.validate(pack(stickers = List(31) { staticSticker })))
            .containsExactly(PackIssue.TooManyStickers(31, 30))
    }

    @Test
    fun staticSticker_over100Kb_isRejected_butExactly100KbPasses() {
        val exact = staticSticker.copy(image = staticSticker.image!!.copy(sizeBytes = 100L * 1024))
        val over = staticSticker.copy(image = staticSticker.image!!.copy(sizeBytes = 100L * 1024 + 1))
        assertThat(PackValidator.validate(pack(stickers = listOf(exact, exact, exact)))).isEmpty()
        assertThat(PackValidator.validate(pack(stickers = listOf(exact, over, exact))))
            .containsExactly(PackIssue.StickerTooLarge(1, 100L * 1024 + 1, 100L * 1024))
    }

    @Test
    fun stickerMustBe512Square() {
        val wrong = staticSticker.copy(image = staticSticker.image!!.copy(width = 512, height = 500))
        assertThat(PackValidator.validate(pack(stickers = listOf(staticSticker, staticSticker, wrong))))
            .containsExactly(PackIssue.StickerWrongSize(2, 512, 500))
    }

    @Test
    fun emojiCount_mustBeOneToThree() {
        val none = staticSticker.copy(emojis = emptyList())
        val four = staticSticker.copy(emojis = listOf("😀", "😂", "😡", "😴"))
        val three = staticSticker.copy(emojis = listOf("😀", "😂", "😡"))
        assertThat(PackValidator.validate(pack(stickers = listOf(none, four, three))))
            .containsExactly(PackIssue.EmojiCount(0, 0), PackIssue.EmojiCount(1, 4))
    }

    @Test
    fun tray_missingTooLargeOrWrongSize() {
        assertThat(PackValidator.validate(pack(tray = null))).containsExactly(PackIssue.TrayMissing)
        assertThat(PackValidator.validate(pack(tray = ImageInfo(50L * 1024 + 1, 96, 96))))
            .containsExactly(PackIssue.TrayTooLarge(50L * 1024 + 1, 50L * 1024))
        assertThat(PackValidator.validate(pack(tray = ImageInfo(4_000, 128, 128))))
            .containsExactly(PackIssue.TrayWrongSize(128, 128))
    }

    @Test
    fun missingStickerFile_isReported() {
        val missing = staticSticker.copy(image = null)
        assertThat(PackValidator.validate(pack(stickers = listOf(staticSticker, staticSticker, missing))))
            .containsExactly(PackIssue.StickerFileMissing(2))
    }

    @Test
    fun animatedStickerInStaticPack_isMixed() {
        val animated = staticSticker.copy(
            image = ImageInfo(200_000, 512, 512, frameCount = 10, frameDurationsMs = List(10) { 50 }),
        )
        assertThat(PackValidator.validate(pack(stickers = listOf(staticSticker, staticSticker, animated))))
            .containsExactly(
                PackIssue.StickerTooLarge(2, 200_000, 100L * 1024),
                PackIssue.MixedStickerTypes(2),
            )
    }

    @Test
    fun animatedPack_limits() {
        fun anim(size: Long, durations: List<Int>) = StickerCandidate(
            listOf("🎉"),
            ImageInfo(size, 512, 512, frameCount = durations.size, frameDurationsMs = durations),
        )
        val ok = anim(400_000, List(20) { 50 })
        assertThat(PackValidator.validate(pack(isAnimated = true, stickers = listOf(ok, ok, ok)))).isEmpty()

        val tooBig = anim(500L * 1024 + 1, List(20) { 50 })
        val shortFrame = anim(100_000, listOf(50, 7, 50))
        val tooLong = anim(100_000, List(11) { 1_000 })
        assertThat(PackValidator.validate(pack(isAnimated = true, stickers = listOf(tooBig, shortFrame, tooLong))))
            .containsExactly(
                PackIssue.StickerTooLarge(0, 500L * 1024 + 1, 500L * 1024),
                PackIssue.FrameTooShort(1, 7, 8),
                PackIssue.AnimationTooLong(2, 11_000, 10_000),
            )
    }

    @Test
    fun staticStickerInAnimatedPack_isMixed() {
        assertThat(PackValidator.validate(pack(isAnimated = true)))
            .containsExactly(
                PackIssue.MixedStickerTypes(0),
                PackIssue.MixedStickerTypes(1),
                PackIssue.MixedStickerTypes(2),
            )
    }

    @Test
    fun nameAndAuthor_requiredAndLimited() {
        assertThat(PackValidator.validate(pack(name = " ", publisher = "")))
            .containsExactly(PackIssue.NameMissing, PackIssue.AuthorMissing)
        val long = "a".repeat(129)
        assertThat(PackValidator.validate(pack(name = long, publisher = long)))
            .containsExactly(PackIssue.NameTooLong(128), PackIssue.AuthorTooLong(128))
    }

    @Test
    fun identifier_mustUseAllowedCharacters() {
        assertThat(PackValidator.validate(pack(identifier = "bad/id"))).containsExactly(PackIssue.InvalidIdentifier)
        assertThat(PackValidator.validate(pack(identifier = ""))).containsExactly(PackIssue.InvalidIdentifier)
    }
}
