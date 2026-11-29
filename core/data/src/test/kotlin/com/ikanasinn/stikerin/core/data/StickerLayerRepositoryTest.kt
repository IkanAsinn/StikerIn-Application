package com.ikanasinn.stikerin.core.data

import android.graphics.Bitmap
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.StickerEdit
import com.ikanasinn.stikerin.core.data.repository.UpdateStickerResult
import com.ikanasinn.stikerin.core.effects.EffectPreset
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.Sticker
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
class StickerLayerRepositoryTest : RepositoryTestBase() {
    private suspend fun newSticker(): Sticker {
        val pack = packs.createPack("A", "B")
        return (stickers.addStaticSticker(pack.id, bitmap(Color.RED), listOf("😀")) as AddStickerResult.Success).sticker
    }

    private fun green(size: Int = 64): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }

    private fun imageLayer(id: String = "img1") = Layer.Image(
        id = id, path = "", maskPath = null, opacity = 1f, x = 256f, y = 256f, scale = 2f, rotationDeg = 0f,
    )

    private fun textLayer() = Layer.Text(
        id = "txt1", text = "Halo", fontId = "bundled:anton", sizeSp = 60f, colorArgb = Color.WHITE, bold = true,
        allCaps = true, align = TextAlign.CENTER, letterSpacingEm = 0.05f, lineHeight = 1.1f, curveDeg = 30f,
        outline = null, shadow = null, background = null, x = 256f, y = 420f, scale = 1f, rotationDeg = -8f,
    )

    private fun halfMask(size: Int = 64) = AlphaMask(size, size).apply {
        for (y in 0 until size) for (x in 0 until size / 2) this[x, y] = 255
    }

    private suspend fun save(sticker: Sticker, edit: StickerEdit) =
        (stickers.updateSticker(sticker.id, edit) as UpdateStickerResult.Success).sticker

    @Test
    fun layersAndEffect_areSaved_andLoadedForEditing() = runTest(dispatcher) {
        val sticker = newSticker()
        val effect = EffectPreset.Burik.effect!!.copy(keepTextSharp = true)
        val saved = save(
            sticker,
            StickerEdit(
                mask = null,
                keepBackground = true,
                layers = listOf(imageLayer(), textLayer()),
                images = mapOf("img1" to LayerImage(green(), halfMask())),
                effect = effect,
            ),
        )

        val image = saved.layers[0] as Layer.Image
        assertThat(File(image.path).isFile).isTrue()
        assertThat(File(image.maskPath!!).isFile).isTrue()
        assertThat(saved.layers[1]).isEqualTo(textLayer())
        assertThat(saved.effect).isEqualTo(effect)

        val editable = stickers.getEditable(sticker.id)!!
        assertThat(editable.sticker.layers).isEqualTo(saved.layers)
        assertThat(editable.sticker.effect).isEqualTo(effect)
        val loaded = editable.images.getValue("img1")
        assertThat(loaded.bitmap.width).isEqualTo(64)
        assertThat(loaded.mask).isEqualTo(halfMask())
        val version = packs.observePack(sticker.packId).first()!!.pack.version
        assertThat(version).isGreaterThan(1)
    }

    @Test
    fun render_includesImageLayers() = runTest(dispatcher) {
        val sticker = newSticker()
        save(sticker, StickerEdit(null, true, listOf(imageLayer()), mapOf("img1" to LayerImage(green(), null))))
        // Green 64 px image, scale 2, centered over the red source.
        assertThat(encoder.lastBitmap!!.getPixel(256, 256)).isEqualTo(Color.GREEN)
        assertThat(encoder.lastBitmap!!.getPixel(20, 20)).isEqualTo(Color.RED)
    }

    @Test
    fun removedLayer_andOldMaskRevision_areDeleted() = runTest(dispatcher) {
        val sticker = newSticker()
        val first = save(sticker, StickerEdit(null, true, listOf(imageLayer()), mapOf("img1" to LayerImage(green(), halfMask()))))
        val firstImage = first.layers.single() as Layer.Image

        // Same layer, new mask: the source file is kept, the old mask revision goes.
        val second = save(sticker, StickerEdit(null, true, listOf(imageLayer()), mapOf("img1" to LayerImage(green(), AlphaMask(64, 64)))))
        val secondImage = second.layers.single() as Layer.Image
        assertThat(secondImage.path).isEqualTo(firstImage.path)
        assertThat(secondImage.maskPath).isNotEqualTo(firstImage.maskPath)
        assertThat(File(firstImage.maskPath!!).exists()).isFalse()
        assertThat(File(secondImage.maskPath!!).isFile).isTrue()

        // Layer removed: all of its files go.
        save(sticker, StickerEdit(null, true))
        assertThat(fileStore.layerFiles(sticker.packId, sticker.id)).isEmpty()
    }

    @Test
    fun fullyOpaqueLayerMask_isStoredAsNoMask() = runTest(dispatcher) {
        val sticker = newSticker()
        val saved = save(sticker, StickerEdit(null, true, listOf(imageLayer()), mapOf("img1" to LayerImage(green(), AlphaMask.opaque(64, 64)))))
        assertThat((saved.layers.single() as Layer.Image).maskPath).isNull()
    }

    @Test
    fun imageLayerWithoutPixels_isDropped() = runTest(dispatcher) {
        val sticker = newSticker()
        val saved = save(sticker, StickerEdit(null, true, listOf(imageLayer(), textLayer()), emptyMap()))
        assertThat(saved.layers).containsExactly(textLayer())
    }

    @Test
    fun identityEffect_isStoredAsNull() = runTest(dispatcher) {
        val sticker = newSticker()
        assertThat(save(sticker, StickerEdit(null, true, effect = EffectPreset.Neutral)).effect).isNull()
    }

    @Test
    fun deleteSticker_removesLayerFiles() = runTest(dispatcher) {
        val sticker = newSticker()
        save(sticker, StickerEdit(null, true, listOf(imageLayer()), mapOf("img1" to LayerImage(green(), halfMask()))))
        assertThat(fileStore.layerFiles(sticker.packId, sticker.id)).hasSize(2)
        stickers.deleteSticker(sticker.id)
        assertThat(fileStore.layerFiles(sticker.packId, sticker.id)).isEmpty()
    }

    @Test
    fun trayFromSticker_isRenderedWithLayers() = runTest(dispatcher) {
        val sticker = newSticker()
        save(sticker, StickerEdit(null, true, listOf(imageLayer()), mapOf("img1" to LayerImage(green(), null))))
        assertThat(packs.setTrayIconFromSticker(sticker.packId, sticker.id)).isTrue()
        assertThat(trayMaker.lastBitmap!!.getPixel(256, 256)).isEqualTo(Color.GREEN)
    }
}
