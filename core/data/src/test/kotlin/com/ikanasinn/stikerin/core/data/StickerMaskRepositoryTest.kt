package com.ikanasinn.stikerin.core.data

import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.UpdateStickerResult
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.webp.FitResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickerMaskRepositoryTest : RepositoryTestBase() {

    /** Keeps the left half of a 512 sticker, removes the right half. */
    private fun leftHalfMask() = AlphaMask(512, 512).apply {
        for (y in 0 until 512) for (x in 0 until 256) this[x, y] = 255
    }

    private suspend fun newSticker(): Sticker {
        val pack = packs.createPack("A", "B")
        return (stickers.addStaticSticker(pack.id, bitmap(Color.RED), listOf("😀")) as AddStickerResult.Success).sticker
    }

    private suspend fun version(packId: String) = packs.observePack(packId).first()!!.pack.version

    @Test
    fun getEditable_returnsSourceAndNoMask_forNewSticker() = runTest(dispatcher) {
        val sticker = newSticker()

        val editable = stickers.getEditable(sticker.id)!!

        assertThat(editable.sticker).isEqualTo(sticker)
        assertThat(editable.source.width).isEqualTo(512)
        assertThat(Color.red(editable.source.getPixel(10, 10))).isEqualTo(255)
        assertThat(editable.mask).isNull()
    }

    @Test
    fun updateMask_savesMask_rendersMaskedImage_bumpsVersion() = runTest(dispatcher) {
        val sticker = newSticker()
        val before = version(sticker.packId)

        val result = stickers.updateMask(sticker.id, leftHalfMask(), keepBackground = false)

        val updated = (result as UpdateStickerResult.Success).sticker
        assertThat(updated.keepBackground).isFalse()
        assertThat(File(updated.maskPath!!).isFile).isTrue()
        // The WebP was rendered from the masked image.
        val rendered = encoder.lastBitmap!!
        assertThat(Color.alpha(rendered.getPixel(10, 10))).isEqualTo(255)
        assertThat(Color.alpha(rendered.getPixel(500, 10))).isEqualTo(0)
        assertThat(version(sticker.packId)).isEqualTo(before + 1)

        // Reloading gives the same mask back (lossless).
        val reloaded = stickers.getEditable(sticker.id)!!
        assertThat(reloaded.mask).isEqualTo(leftHalfMask())
        assertThat(reloaded.sticker.keepBackground).isFalse()
    }

    @Test
    fun updateMask_null_removesMaskFile_andRendersSource() = runTest(dispatcher) {
        val sticker = newSticker()
        val masked = (stickers.updateMask(sticker.id, leftHalfMask(), false) as UpdateStickerResult.Success).sticker

        val cleared = (stickers.updateMask(sticker.id, null, keepBackground = true) as UpdateStickerResult.Success).sticker

        assertThat(cleared.maskPath).isNull()
        assertThat(cleared.keepBackground).isTrue()
        assertThat(File(masked.maskPath!!).exists()).isFalse()
        assertThat(Color.alpha(encoder.lastBitmap!!.getPixel(500, 10))).isEqualTo(255)
        assertThat(stickers.getEditable(sticker.id)!!.mask).isNull()
    }

    @Test
    fun updateMask_tooLarge_changesNothing() = runTest(dispatcher) {
        val sticker = newSticker()
        val before = version(sticker.packId)
        encoder.result = FitResult.TooLarge(smallestSize = 130_000, limitBytes = 102_400)

        val result = stickers.updateMask(sticker.id, leftHalfMask(), false)

        assertThat(result).isEqualTo(UpdateStickerResult.TooLarge(130_000, 102_400))
        assertThat(version(sticker.packId)).isEqualTo(before)
        assertThat(stickers.getEditable(sticker.id)!!.mask).isNull()
    }

    @Test
    fun updateMask_missingSticker_isNotFound() = runTest(dispatcher) {
        assertThat(stickers.updateMask("nope", null, true)).isEqualTo(UpdateStickerResult.NotFound)
        assertThat(stickers.getEditable("nope")).isNull()
    }

    @Test
    fun updateMask_onTraySticker_refreshesTrayWithMaskedImage() = runTest(dispatcher) {
        val sticker = newSticker() // first sticker -> default tray source
        val trayCalls = trayMaker.calls

        stickers.updateMask(sticker.id, leftHalfMask(), false)

        assertThat(trayMaker.calls).isEqualTo(trayCalls + 1)
        assertThat(Color.alpha(trayMaker.lastBitmap!!.getPixel(500, 10))).isEqualTo(0)
    }

    @Test
    fun updateMask_onOtherSticker_keepsTray() = runTest(dispatcher) {
        val first = newSticker()
        val second = (stickers.addStaticSticker(first.packId, bitmap(), listOf("😂")) as AddStickerResult.Success).sticker
        val trayCalls = trayMaker.calls

        stickers.updateMask(second.id, leftHalfMask(), false)

        assertThat(trayMaker.calls).isEqualTo(trayCalls)
    }

    @Test
    fun setTrayIconFromSticker_usesMaskedImage_andTrayThenFollowsThatSticker() = runTest(dispatcher) {
        val first = newSticker()
        val second = (stickers.addStaticSticker(first.packId, bitmap(), listOf("😂")) as AddStickerResult.Success).sticker
        stickers.updateMask(second.id, leftHalfMask(), false)

        assertThat(packs.setTrayIconFromSticker(first.packId, second.id)).isTrue()
        assertThat(Color.alpha(trayMaker.lastBitmap!!.getPixel(500, 10))).isEqualTo(0)

        // Now edits to the second sticker refresh the tray, edits to the first do not.
        val calls = trayMaker.calls
        stickers.updateMask(first.id, leftHalfMask(), false)
        assertThat(trayMaker.calls).isEqualTo(calls)
        stickers.updateMask(second.id, null, true)
        assertThat(trayMaker.calls).isEqualTo(calls + 1)
    }

    @Test
    fun deleteSticker_removesMaskFileToo() = runTest(dispatcher) {
        val sticker = newSticker()
        val masked = (stickers.updateMask(sticker.id, leftHalfMask(), false) as UpdateStickerResult.Success).sticker

        stickers.deleteSticker(sticker.id)

        assertThat(File(masked.maskPath!!).exists()).isFalse()
    }
}
