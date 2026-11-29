package com.ikanasinn.stikerin.core.data

import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.AnimatedTiming
import com.ikanasinn.stikerin.core.data.repository.StickerEdit
import com.ikanasinn.stikerin.core.data.repository.UpdateStickerResult
import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.model.TextAlign
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimatedStickerRepositoryTest : RepositoryTestBase() {

    private fun inputFile(): File = tempFolder.newFile("input.gif").apply { writeBytes(ByteArray(64) { 3 }) }

    private suspend fun addAnimated(packId: String): AddStickerResult =
        stickers.addAnimatedSticker(packId, inputFile(), isGif = true, crop = CropState(), emojis = listOf("😀"))

    private suspend fun newAnimated(): Sticker {
        val pack = packs.createPack("A", "B", isAnimated = true)
        return (addAnimated(pack.id) as AddStickerResult.Success).sticker
    }

    @Test
    fun addAnimated_copiesSource_encodesDefaultClip_setsTray() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B", isAnimated = true)

        val result = addAnimated(pack.id) as AddStickerResult.Success

        val source = result.sticker.source as StickerSource.Gif
        assertThat(File(source.path).readBytes()).hasLength(64)
        assertThat(File(source.path).parentFile).isEqualTo(fileStore.packDir(pack.id))
        assertThat(source.trimStartMs).isEqualTo(0)
        assertThat(source.trimEndMs).isEqualTo(StickerSource.Animated.DEFAULT_DURATION_MS)
        assertThat(source.fps).isEqualTo(StickerSource.Animated.DEFAULT_FPS)
        assertThat(result.adjusted).isFalse()
        // 4 s at 15 fps, each frame cropped to the sticker square.
        assertThat(animatedEncoder.lastFrames).hasSize(60)
        assertThat(animatedEncoder.lastFrames.first().width).isEqualTo(512)
        assertThat(File(result.sticker.renderedPath!!).length()).isEqualTo(60_000)
        assertThat(trayMaker.calls).isEqualTo(1)
        assertThat(frameSource.closed).isTrue()

        val stored = packs.observePack(pack.id).first()!!
        assertThat(stored.stickers).containsExactly(result.sticker)
        assertThat(stored.pack.trayIconPath).isNotNull()
    }

    @Test
    fun addAnimated_shortSource_trimsToItsLength() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B", isAnimated = true)
        val short = FakeFrameSource(durationMs = 1_500)
        val repo = stickersWith(short)

        val sticker = (repo.addAnimatedSticker(pack.id, inputFile(), true, CropState(), listOf("😀")) as AddStickerResult.Success).sticker

        assertThat((sticker.source as StickerSource.Animated).trimEndMs).isEqualTo(1_500)
    }

    @Test
    fun addAnimated_toStaticPack_isWrongType_andStaticToAnimatedPackToo() = runTest(dispatcher) {
        val static = packs.createPack("A", "B")
        val animatedPack = packs.createPack("C", "D", isAnimated = true)

        assertThat(addAnimated(static.id)).isEqualTo(AddStickerResult.WrongPackType)
        assertThat(stickers.addStaticSticker(animatedPack.id, bitmap(), listOf("😀"))).isEqualTo(AddStickerResult.WrongPackType)
        assertThat(fileStore.packDir(static.id).listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun addAnimated_tooBigEvenShortened_returnsTooLarge_andLeavesNoFiles() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B", isAnimated = true)
        animatedEncoder.bytesPerFrame = 100_000

        val result = addAnimated(pack.id)

        assertThat(result).isInstanceOf(AddStickerResult.TooLarge::class.java)
        assertThat(fileStore.packDir(pack.id).listFiles().orEmpty().toList()).isEmpty()
        assertThat(packs.observePack(pack.id).first()!!.stickers).isEmpty()
    }

    @Test
    fun addAnimated_unreadableSource_returnsUnreadable() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B", isAnimated = true)
        val repo = stickersWith(null)

        assertThat(repo.addAnimatedSticker(pack.id, inputFile(), true, CropState(), listOf("😀")))
            .isEqualTo(AddStickerResult.UnreadableSource)
        assertThat(fileStore.packDir(pack.id).listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun addAnimated_overLimitAtDefault_dropsFps_andStoresKeptTiming() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B", isAnimated = true)
        // 60 frames are too big at any quality; 10 fps (40 frames) at the lowest quality fits.
        animatedEncoder.bytesPerFrame = 40_000

        val result = addAnimated(pack.id) as AddStickerResult.Success

        val source = result.sticker.source as StickerSource.Animated
        assertThat(result.adjusted).isTrue()
        assertThat(source.fps).isLessThan(StickerSource.Animated.DEFAULT_FPS)
        val stored = packs.observePack(pack.id).first()!!.stickers.single().source as StickerSource.Animated
        assertThat(stored.fps).isEqualTo(source.fps)
    }

    @Test
    fun getEditable_animated_givesCroppedFirstFrame_andNoMask() = runTest(dispatcher) {
        val sticker = newAnimated()

        val editable = stickers.getEditable(sticker.id)!!

        assertThat(editable.source.width).isEqualTo(512)
        assertThat(editable.source.height).isEqualTo(512)
        assertThat(editable.mask).isNull()
    }

    @Test
    fun addAnimated_encoderFailure_propagates_andLeavesNoFiles() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B", isAnimated = true)
        animatedEncoder.failure = IllegalStateException("Animated WebP encoding failed")

        // Not "unreadable": the source opened fine, saving failed.
        val error = runCatching { addAnimated(pack.id) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalStateException::class.java)
        assertThat(fileStore.packDir(pack.id).listFiles().orEmpty().toList()).isEmpty()
        assertThat(packs.observePack(pack.id).first()!!.stickers).isEmpty()
    }

    @Test
    fun updateSticker_animated_encoderFailure_propagates_insteadOfNotFound() = runTest(dispatcher) {
        val sticker = newAnimated()
        animatedEncoder.failure = OutOfMemoryError()

        val error = runCatching { stickers.updateSticker(sticker.id, StickerEdit(mask = AlphaMask.opaque(512, 512), keepBackground = true, layers = emptyList())) }
            .exceptionOrNull()

        assertThat(error).isInstanceOf(OutOfMemoryError::class.java)
        assertThat(packs.observePack(sticker.packId).first()!!.stickers).containsExactly(sticker)
    }

    @Test
    fun updateSticker_animated_missingSource_isNotFound() = runTest(dispatcher) {
        val sticker = newAnimated()
        File((sticker.source as StickerSource.Gif).path).delete()

        assertThat(stickers.updateSticker(sticker.id, StickerEdit(mask = AlphaMask.opaque(512, 512), keepBackground = true, layers = emptyList())))
            .isEqualTo(UpdateStickerResult.NotFound)
    }

    @Test
    fun updateSticker_animated_newTimingAndLayers_reencodes_ignoresMask() = runTest(dispatcher) {
        val sticker = newAnimated()
        val text = Layer.Text(
            id = "t1", text = "Halo", fontId = "x", sizeSp = 64f, colorArgb = Color.WHITE, bold = false,
            allCaps = false, align = TextAlign.CENTER, letterSpacingEm = 0f, lineHeight = 1.1f, curveDeg = 0f,
            outline = null, shadow = null, background = null, x = 256f, y = 400f, scale = 1f, rotationDeg = 0f,
        )

        val result = stickers.updateSticker(
            sticker.id,
            StickerEdit(
                mask = AlphaMask.opaque(512, 512),
                keepBackground = false,
                layers = listOf(text),
                timing = AnimatedTiming(trimStartMs = 1_000, trimEndMs = 3_000, fps = 10),
            ),
        ) as UpdateStickerResult.Success

        val source = result.sticker.source as StickerSource.Gif
        assertThat(source.trimStartMs).isEqualTo(1_000)
        assertThat(source.trimEndMs).isEqualTo(3_000)
        assertThat(source.fps).isEqualTo(10)
        assertThat(source.path).isEqualTo((sticker.source as StickerSource.Gif).path)
        assertThat(result.sticker.maskPath).isNull()
        assertThat(result.sticker.keepBackground).isTrue()
        assertThat(animatedEncoder.lastFrames).hasSize(20)
        assertThat(File(sticker.renderedPath!!).exists()).isFalse()
        assertThat(File(result.sticker.renderedPath!!).exists()).isTrue()

        val stored = packs.observePack(sticker.packId).first()!!.stickers.single()
        assertThat(stored.source).isEqualTo(source)
        assertThat(stored.layers).containsExactly(text)
    }

    @Test
    fun deleteSticker_animated_removesSourceFile() = runTest(dispatcher) {
        val sticker = newAnimated()
        val path = (sticker.source as StickerSource.Gif).path

        stickers.deleteSticker(sticker.id)

        assertThat(File(path).exists()).isFalse()
        assertThat(fileStore.packDir(sticker.packId).listFiles().orEmpty().map { it.name }).doesNotContain(File(path).name)
    }

    @Test
    fun setTrayIconFromSticker_animated_usesFirstFrame() = runTest(dispatcher) {
        val sticker = newAnimated()
        trayMaker.calls = 0

        assertThat(packs.setTrayIconFromSticker(sticker.packId, sticker.id)).isTrue()
        assertThat(trayMaker.calls).isEqualTo(1)
        assertThat(trayMaker.lastBitmap!!.width).isEqualTo(512)
    }

    private fun stickersWith(source: FakeFrameSource?) = com.ikanasinn.stikerin.core.data.repository.OfflineStickerRepository(
        db.packDao(), db.stickerDao(), fileStore, encoder, trayMaker, renderer,
        com.ikanasinn.stikerin.core.data.render.AnimatedStickerRenderer(
            renderer,
            { source ?: throw java.io.IOException("unreadable") },
            animatedEncoder,
        ),
        com.ikanasinn.stikerin.core.database.RoomTransactionRunner(db), io, clock,
    )
}
