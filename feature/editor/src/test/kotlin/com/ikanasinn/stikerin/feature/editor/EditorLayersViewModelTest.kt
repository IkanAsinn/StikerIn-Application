package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.effects.EffectPreset
import com.ikanasinn.stikerin.core.fonts.FontCategory
import com.ikanasinn.stikerin.core.fonts.FontIds
import com.ikanasinn.stikerin.core.fonts.ImportFontResult
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.segmentation.SegmentationAvailability
import com.ikanasinn.stikerin.core.testing.FakeFontRepository
import com.ikanasinn.stikerin.core.testing.FakePackRepository
import com.ikanasinn.stikerin.core.testing.FakeSegmenter
import com.ikanasinn.stikerin.core.testing.FakeStickerRepository
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
import com.ikanasinn.stikerin.core.testing.testPack
import com.ikanasinn.stikerin.core.testing.testSticker
import com.ikanasinn.stikerin.feature.editor.mask.BrushMode
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorLayersViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val other = testSticker("s2", packId = "p2").copy(renderedPath = "/packs/p2/s2.webp")
    private val packs = FakePackRepository(
        listOf(
            PackWithStickers(testPack("p1"), listOf(testSticker("s1").copy(renderedPath = "/packs/p1/s1.webp"))),
            PackWithStickers(testPack("p2", name = "Lain"), listOf(other)),
        ),
    )
    private val stickers = FakeStickerRepository(packs).apply {
        sources["s1"] = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    }
    private val segmenter = FakeSegmenter()
    private val fonts = FakeFontRepository()
    private val images = FakeLayerImageLoader()

    private fun viewModel() = EditorViewModel(
        SavedStateHandle(mapOf(EditorViewModel.STICKER_ID_ARG to "s1")),
        stickers,
        packs,
        segmenter,
        fonts,
        StickerRenderer(TypefaceResolver { Typeface.DEFAULT }),
        images,
        FakeAnimationPreviewer(),
        main.dispatcher,
    )

    private fun EditorViewModel.addText(): Layer.Text {
        selectTab(EditorTab.Text)
        addTextLayer("Halo")
        return uiState.value.selectedText!!
    }

    private fun EditorViewModel.addImage(): Layer.Image {
        selectTab(EditorTab.Image)
        addImageFromUri(Uri.parse("content://picked"))
        return uiState.value.selectedImage!!
    }

    @Test
    fun addText_selectsNewLayer_andIsUndoable() = runTest {
        val vm = viewModel()
        val layer = vm.addText()
        assertThat(layer.text).isEqualTo("Halo")
        assertThat(vm.uiState.value.layers).containsExactly(layer)
        assertThat(vm.uiState.value.hasChanges).isTrue()
        vm.undo()
        assertThat(vm.uiState.value.layers).isEmpty()
        assertThat(vm.uiState.value.selectedLayerId).isNull()
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun typing_isOneUndoStep_butToggleIsSeparate() = runTest {
        val vm = viewModel()
        vm.addText()
        vm.editText(TextEdit.Content("H"))
        vm.editText(TextEdit.Content("Ha"))
        vm.editText(TextEdit.Content("Hai"))
        vm.editText(TextEdit.Bold(true))
        assertThat(vm.uiState.value.selectedText!!.bold).isTrue()

        vm.undo()
        assertThat(vm.uiState.value.selectedText!!.bold).isFalse()
        assertThat(vm.uiState.value.selectedText!!.text).isEqualTo("Hai")
        vm.undo()
        assertThat(vm.uiState.value.selectedText!!.text).isEqualTo("Halo")
    }

    @Test
    fun textEdits_areClamped() = runTest {
        val vm = viewModel()
        vm.addText()
        vm.editText(TextEdit.Size(10_000f))
        vm.editText(TextEdit.Curve(-999f))
        vm.editText(TextEdit.OutlineWidth(0f))
        val layer = vm.uiState.value.selectedText!!
        assertThat(layer.sizeSp).isEqualTo(EditorViewModel.MAX_TEXT_SIZE)
        assertThat(layer.curveDeg).isEqualTo(-EditorViewModel.MAX_CURVE)
        assertThat(layer.outline!!.widthPx).isEqualTo(EditorViewModel.MIN_OUTLINE)
        vm.editText(TextEdit.Outline(false))
        vm.editText(TextEdit.Shadow(true))
        vm.editText(TextEdit.Background(true))
        vm.editText(TextEdit.BackgroundColor(0xFFFF0000.toInt()))
        val styled = vm.uiState.value.selectedText!!
        assertThat(styled.outline).isNull()
        assertThat(styled.shadow).isNotNull()
        assertThat(styled.background!!.colorArgb).isEqualTo(0xFFFF0000.toInt())
    }

    @Test
    fun gesture_grabsLayerUnderFinger_movesScalesRotates_asOneUndoStep() = runTest {
        val vm = viewModel()
        val layer = vm.addText()
        vm.clearSelection()

        assertThat(vm.layerGestureStart(MaskPoint(layer.x, layer.y))).isTrue()
        assertThat(vm.uiState.value.selectedLayerId).isEqualTo(layer.id)
        vm.layerGestureTransform(dx = 10f, dy = 0f, zoom = 1f, rotationDeg = 0f)
        vm.layerGestureTransform(dx = 0f, dy = -20f, zoom = 2f, rotationDeg = 15f)
        vm.layerGestureEnd()
        val moved = vm.uiState.value.selectedText!!
        assertThat(moved.x).isEqualTo(layer.x + 10f)
        assertThat(moved.y).isEqualTo(layer.y - 20f)
        assertThat(moved.scale).isEqualTo(2f)
        assertThat(moved.rotationDeg).isEqualTo(15f)

        vm.undo()
        assertThat(vm.uiState.value.layers.single()).isEqualTo(layer)
    }

    @Test
    fun gesture_onEmptyArea_clearsSelection_andTapWithoutMoveAddsNoHistory() = runTest {
        val vm = viewModel()
        val layer = vm.addText()
        assertThat(vm.layerGestureStart(MaskPoint(5f, 5f))).isFalse()
        assertThat(vm.uiState.value.selectedLayerId).isNull()

        vm.undo() // removes the added text: only one entry in history
        assertThat(vm.uiState.value.layers).isEmpty()
        vm.redo()
        assertThat(vm.layerGestureStart(MaskPoint(layer.x, layer.y))).isTrue()
        vm.layerGestureEnd()
        assertThat(vm.uiState.value.canRedo).isFalse()
        vm.undo()
        assertThat(vm.uiState.value.layers).isEmpty()
    }

    @Test
    fun gesture_inTextTab_ignoresImageLayers() = runTest {
        val vm = viewModel()
        val image = vm.addImage()
        vm.selectTab(EditorTab.Text)
        assertThat(vm.layerGestureStart(MaskPoint(image.x, image.y))).isFalse()
        vm.selectTab(EditorTab.Image)
        assertThat(vm.layerGestureStart(MaskPoint(image.x, image.y))).isTrue()
    }

    @Test
    fun hiddenLayers_cannotBeGrabbed_reorderAndDeleteAreUndoable() = runTest {
        val vm = viewModel()
        val a = vm.addText()
        val b = vm.addText()
        vm.toggleLayerHidden(b.id)
        assertThat(vm.uiState.value.layers.last().hidden).isTrue()
        // b is on top but hidden: the finger reaches a below it.
        vm.clearSelection()
        assertThat(vm.layerGestureStart(MaskPoint(a.x, a.y))).isTrue()
        assertThat(vm.uiState.value.selectedLayerId).isEqualTo(a.id)
        vm.layerGestureEnd()

        vm.reorderLayers(listOf(b.id, a.id))
        assertThat(vm.uiState.value.layers.map { it.id }).containsExactly(b.id, a.id).inOrder()
        vm.deleteLayer(a.id)
        assertThat(vm.uiState.value.layers.map { it.id }).containsExactly(b.id)
        vm.undo()
        vm.undo()
        assertThat(vm.uiState.value.layers.map { it.id }).containsExactly(a.id, b.id).inOrder()
        // An order that does not match the layers is ignored.
        vm.reorderLayers(listOf(a.id))
        assertThat(vm.uiState.value.layers).hasSize(2)
    }

    @Test
    fun selectFont_bundled_appliesImmediately() = runTest {
        val vm = viewModel()
        vm.addText()
        vm.selectFont(FontIds.DEFAULT)
        assertThat(vm.uiState.value.selectedText!!.fontId).isEqualTo(FontIds.DEFAULT)
        assertThat(fonts.downloads).isEmpty()
    }

    @Test
    fun selectFont_google_downloadsThenApplies() = runTest {
        val vm = viewModel()
        vm.addText()
        val oswald = FontIds.google("Oswald")
        vm.selectFont(oswald)
        assertThat(fonts.downloads).containsExactly(oswald)
        assertThat(vm.uiState.value.selectedText!!.fontId).isEqualTo(oswald)
        assertThat(vm.uiState.value.downloadingFontId).isNull()
        assertThat(vm.uiState.value.fonts.first { it.id == oswald }.available).isTrue()
    }

    @Test
    fun selectFont_downloadFailure_showsError_keepsFont() = runTest {
        fonts.downloadSucceeds = false
        val vm = viewModel()
        val layer = vm.addText()
        vm.selectFont(FontIds.google("Oswald"))
        assertThat(vm.uiState.value.selectedText!!.fontId).isEqualTo(layer.fontId)
        assertThat(vm.uiState.value.error).isEqualTo(EditorError.FontDownloadFailed)
    }

    @Test
    fun importFont_appliesAndOpensMine_invalidShowsError() = runTest {
        val vm = viewModel()
        vm.addText()
        vm.importFont(Uri.parse("content://font"))
        assertThat(vm.uiState.value.selectedText!!.fontId).isEqualTo(FontIds.imported("x"))
        assertThat(vm.uiState.value.fontCategory).isEqualTo(FontCategory.Mine)

        fonts.importResult = ImportFontResult.Invalid
        vm.importFont(Uri.parse("content://bad"))
        assertThat(vm.uiState.value.error).isEqualTo(EditorError.FontImportInvalid)
    }

    @Test
    fun addImage_fitsAndSelects_failureShowsError() = runTest {
        val vm = viewModel()
        val layer = vm.addImage()
        // 100x50 image → longest side becomes 320 sticker px.
        assertThat(layer.scale).isEqualTo(3.2f)
        assertThat(vm.uiState.value.images[layer.id]!!.bitmap.width).isEqualTo(100)

        images.bitmap = null
        vm.addImageFromUri(Uri.parse("content://broken"))
        assertThat(vm.uiState.value.error).isEqualTo(EditorError.ImageLoadFailed)
        assertThat(vm.uiState.value.layers).hasSize(1)
    }

    @Test
    fun stickerChoices_listOtherStickers_andAddFromSticker() = runTest {
        val vm = viewModel()
        val choices = vm.uiState.value.stickerChoices
        assertThat(choices.map { it.id }).containsExactly("s2")
        assertThat(choices.single().packName).isEqualTo("Lain")
        vm.selectTab(EditorTab.Image)
        vm.addImageFromSticker(choices.single())
        assertThat(images.loadedPaths).containsExactly("/packs/p2/s2.webp")
        assertThat(vm.uiState.value.selectedImage).isNotNull()
    }

    @Test
    fun imageBackground_removeAndRestore() = runTest {
        val vm = viewModel()
        val layer = vm.addImage()
        vm.removeImageBackground()
        val mask = vm.uiState.value.images[layer.id]!!.mask!!
        assertThat(mask.width).isEqualTo(100)
        assertThat(mask[99, 0]).isEqualTo(0)
        vm.restoreImageBackground()
        assertThat(vm.uiState.value.images[layer.id]!!.mask).isNull()
        vm.undo()
        assertThat(vm.uiState.value.images[layer.id]!!.mask).isNotNull()
    }

    @Test
    fun imageBackground_unsupported_orFailed() = runTest {
        segmenter.result = null
        val vm = viewModel()
        vm.addImage()
        vm.removeImageBackground()
        assertThat(vm.uiState.value.error).isEqualTo(EditorError.LayerAutoRemoveFailed)
        assertThat(vm.uiState.value.layerAutoBusy).isFalse()

        segmenter.availability = SegmentationAvailability.Unsupported
        val unsupported = viewModel()
        unsupported.addImage()
        unsupported.removeImageBackground()
        assertThat(segmenter.segmentCalls).isEqualTo(1)
    }

    @Test
    fun imageMaskStroke_paintsInImagePixels_andUndoKeepsHistoryIntact() = runTest {
        val vm = viewModel()
        val layer = vm.addImage() // 100x50 at scale 3.2, centered on 256,256
        vm.setImageMaskEditing(true)
        vm.setBrushMode(BrushMode.Erase)
        vm.setBrushRadius(8f)
        // Sticker center = image center (50, 25).
        vm.strokeStart(MaskPoint(256f, 256f))
        vm.strokeEnd()
        val mask = vm.uiState.value.images[layer.id]!!.mask!!
        assertThat(mask[50, 25]).isEqualTo(0)
        assertThat(mask[0, 0]).isEqualTo(255)
        // The base mask is untouched.
        assertThat(vm.uiState.value.mask!!.isFullyOpaque).isTrue()

        vm.undo()
        assertThat(vm.uiState.value.images[layer.id]!!.mask).isNull()
    }

    @Test
    fun brush_inTextTab_doesNothing() = runTest {
        val vm = viewModel()
        vm.selectTab(EditorTab.Text)
        vm.strokeStart(MaskPoint(10f, 10f))
        assertThat(vm.uiState.value.mask!!.isFullyOpaque).isTrue()
        assertThat(vm.uiState.value.canUndo).isFalse()
    }

    @Test
    fun effect_presetsSlidersAndPreview() = runTest {
        val vm = viewModel()
        vm.selectTab(EditorTab.Effect)
        vm.setEffectPreset(EffectPreset.Pixel)
        assertThat(vm.uiState.value.effect).isEqualTo(EffectPreset.Pixel.effect)
        advanceUntilIdle()
        assertThat(vm.uiState.value.effectPreview).isNotNull()

        vm.editEffect(EffectEdit.Noise(0.2f))
        vm.editEffect(EffectEdit.Noise(0.4f))
        vm.editEffect(EffectEdit.KeepTextSharp(true))
        assertThat(vm.uiState.value.effect!!.noise).isEqualTo(0.4f)
        assertThat(vm.uiState.value.effect!!.keepTextSharp).isTrue()
        vm.undo() // keepTextSharp
        vm.undo() // both noise steps
        assertThat(vm.uiState.value.effect).isEqualTo(EffectPreset.Pixel.effect)

        vm.setEffectPreset(EffectPreset.Original)
        assertThat(vm.uiState.value.effect).isNull()
        assertThat(vm.uiState.value.effectPreview).isNull()
    }

    /** A red 100 px square in the middle of a transparent canvas. */
    private fun useSmallSubject() {
        stickers.sources["s1"] = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply {
            for (y in 206 until 306) for (x in 206 until 306) setPixel(x, y, Color.RED)
        }
    }

    /** Alpha at a point that only a subject zoomed to the canvas covers. */
    private fun EditorViewModel.previewAlphaOutsideSubject(): Int =
        Color.alpha(uiState.value.effectPreview!!.getPixel(100, 100))

    @Test
    fun effectPreview_isZoomedLikeTheSavedSticker_onTheEffectTabOnly() = runTest {
        useSmallSubject()
        val vm = viewModel()
        vm.selectTab(EditorTab.Effect)
        vm.setEffectPreset(EffectPreset.Pixel)
        advanceUntilIdle()
        assertThat(vm.previewAlphaOutsideSubject()).isEqualTo(255)

        // The brush works in sticker pixels, so the zoomed picture goes away at once.
        vm.selectTab(EditorTab.Mask)
        assertThat(vm.uiState.value.effectPreview).isNull()
        advanceUntilIdle()
        assertThat(vm.previewAlphaOutsideSubject()).isEqualTo(0)

        vm.selectTab(EditorTab.Effect)
        advanceUntilIdle()
        assertThat(vm.previewAlphaOutsideSubject()).isEqualTo(255)
    }

    @Test
    fun effectPreview_isNotZoomedWithAutoFitOff() = runTest {
        useSmallSubject()
        val vm = viewModel()
        vm.setAutoFit(false)
        vm.selectTab(EditorTab.Effect)
        vm.setEffectPreset(EffectPreset.Pixel)
        advanceUntilIdle()
        assertThat(vm.previewAlphaOutsideSubject()).isEqualTo(0)
    }

    @Test
    fun selectingALayerFromTheEffectTab_dropsTheZoomedPreview() = runTest {
        useSmallSubject()
        val vm = viewModel()
        val layer = vm.addText()
        vm.selectTab(EditorTab.Effect)
        vm.setEffectPreset(EffectPreset.Pixel)
        advanceUntilIdle()
        assertThat(vm.uiState.value.effectPreview).isNotNull()

        vm.selectLayer(layer.id)
        assertThat(vm.uiState.value.tab).isEqualTo(EditorTab.Text)
        assertThat(vm.uiState.value.effectPreview).isNull()
        advanceUntilIdle()
        assertThat(vm.previewAlphaOutsideSubject()).isEqualTo(0)
    }

    @Test
    fun effect_slidersBackToNeutral_isNoEffect() = runTest {
        val vm = viewModel()
        vm.editEffect(EffectEdit.Resolution(100))
        assertThat(vm.uiState.value.effect!!.resolutionPx).isEqualTo(100)
        vm.editEffect(EffectEdit.Resolution(512))
        assertThat(vm.uiState.value.effect).isNull()
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun separateSliderDrags_areSeparateUndoSteps() = runTest {
        val vm = viewModel()
        vm.addText()
        vm.uiState.test {
            vm.editText(TextEdit.Size(80f))
            vm.editText(TextEdit.Size(100f))
            vm.endEdit() // finger lifted
            vm.editText(TextEdit.Size(150f))
            assertThat(expectMostRecentItem().selectedText!!.sizeSp).isEqualTo(150f)

            vm.undo()
            assertThat(awaitItem().selectedText!!.sizeSp).isEqualTo(100f)
            vm.undo()
            assertThat(awaitItem().selectedText!!.sizeSp).isEqualTo(64f)
        }
    }

    @Test
    fun keepTextSharp_survivesSlidersBackToNeutral() = runTest {
        val vm = viewModel()
        vm.editEffect(EffectEdit.Resolution(100))
        vm.editEffect(EffectEdit.KeepTextSharp(true))
        vm.editEffect(EffectEdit.Resolution(512))
        assertThat(vm.uiState.value.effect).isNull()

        vm.editEffect(EffectEdit.Noise(0.3f))
        assertThat(vm.uiState.value.effect!!.keepTextSharp).isTrue()
        vm.setEffectPreset(EffectPreset.Original)
        vm.setEffectPreset(EffectPreset.Pixel)
        assertThat(vm.uiState.value.effect!!.keepTextSharp).isTrue()
    }

    @Test
    fun keepTextSharp_fromLoadedSticker_survivesOriginalThenPreset() = runTest {
        stickers.updateSticker(
            "s1",
            com.ikanasinn.stikerin.core.data.repository.StickerEdit(
                null, true, effect = EffectPreset.Burik.effect!!.copy(keepTextSharp = true),
            ),
        )
        val vm = viewModel()
        assertThat(vm.uiState.value.effect!!.keepTextSharp).isTrue()

        vm.setEffectPreset(EffectPreset.Original)
        vm.setEffectPreset(EffectPreset.Pixel)

        assertThat(vm.uiState.value.effect!!.keepTextSharp).isTrue()
    }

    @Test
    fun cancelledStroke_keepsRedo() = runTest {
        val vm = viewModel()
        vm.addText()
        vm.undo()
        assertThat(vm.uiState.value.canRedo).isTrue()
        vm.selectTab(EditorTab.Mask)

        vm.strokeStart(MaskPoint(100f, 100f)) // first finger
        vm.strokeCancel() // second finger: it is a pinch

        assertThat(vm.uiState.value.canRedo).isTrue()
        assertThat(vm.uiState.value.mask!!.isFullyOpaque).isTrue()
        vm.redo()
        assertThat(vm.uiState.value.layers).hasSize(1)
    }

    @Test
    fun save_sendsLayersImagesAndEffect_thenReloadsUnchanged() = runTest {
        val vm = viewModel()
        val text = vm.addText()
        val image = vm.addImage()
        vm.removeImageBackground()
        vm.setEffectPreset(EffectPreset.Burik)
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(EditorEvent.Saved)
        }
        val (_, edit) = stickers.updates.single()
        assertThat(edit.layers.map { it.id }).containsExactly(text.id, image.id).inOrder()
        assertThat(edit.images.keys).containsExactly(image.id)
        assertThat(edit.images.getValue(image.id).mask).isNotNull()
        assertThat(edit.effect).isEqualTo(EffectPreset.Burik.effect)

        // Reopening shows the saved state without unsaved changes.
        val reopened = viewModel()
        assertThat(reopened.uiState.value.layers.map { it.id }).containsExactly(text.id, image.id).inOrder()
        assertThat(reopened.uiState.value.effect).isEqualTo(EffectPreset.Burik.effect)
        assertThat(reopened.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun selectTab_keepsMatchingSelection_switchesOtherwise() = runTest {
        val vm = viewModel()
        val text = vm.addText()
        val image = vm.addImage()
        assertThat(vm.uiState.value.selectedLayerId).isEqualTo(image.id)
        vm.selectTab(EditorTab.Text)
        assertThat(vm.uiState.value.selectedLayerId).isEqualTo(text.id)
        vm.selectLayer(image.id)
        assertThat(vm.uiState.value.tab).isEqualTo(EditorTab.Image)
        vm.selectTab(EditorTab.Animation)
        assertThat(vm.uiState.value.tab).isEqualTo(EditorTab.Image)
    }
}
