package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.data.repository.UpdateStickerResult
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.SegmentationAvailability
import com.ikanasinn.stikerin.core.segmentation.SubjectSegmenterGateway
import com.ikanasinn.stikerin.core.testing.FakeFontRepository
import com.ikanasinn.stikerin.core.testing.FakePackRepository
import com.ikanasinn.stikerin.core.testing.FakeSegmenter
import com.ikanasinn.stikerin.core.testing.FakeStickerRepository
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
import com.ikanasinn.stikerin.core.testing.testPack
import com.ikanasinn.stikerin.core.testing.testSticker
import com.ikanasinn.stikerin.feature.editor.mask.BrushMode
import com.ikanasinn.stikerin.feature.editor.mask.BrushSettings
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class EditorViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val packs = FakePackRepository(listOf(PackWithStickers(testPack("p1"), listOf(testSticker("s1")))))
    private val stickers = FakeStickerRepository(packs).apply {
        sources["s1"] = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }
    private val segmenter = FakeSegmenter()
    private val fonts = FakeFontRepository()
    private val images = FakeLayerImageLoader()

    private fun viewModel(
        id: String = "s1",
        autoRemove: Boolean = false,
        gateway: SubjectSegmenterGateway = segmenter,
    ) = EditorViewModel(
        SavedStateHandle(mapOf(EditorViewModel.STICKER_ID_ARG to id, EditorViewModel.AUTO_REMOVE_ARG to autoRemove)),
        stickers,
        packs,
        gateway,
        fonts,
        StickerRenderer(TypefaceResolver { Typeface.DEFAULT }),
        images,
        FakeAnimationPreviewer(),
        main.dispatcher,
    )

    @Test
    fun load_withoutMask_startsOpaqueWithOriginalBackground() = runTest {
        val vm = viewModel()
        val state = vm.uiState.value
        assertThat(state.loading).isFalse()
        assertThat(state.mask!!.isFullyOpaque).isTrue()
        assertThat(state.autoRemove).isFalse()
        assertThat(state.hasChanges).isFalse()
        assertThat(state.canSave).isFalse()
        assertThat(segmenter.segmentCalls).isEqualTo(0)
    }

    @Test
    fun autoFit_startsOn_andCanBeTurnedOffAndUndone() = runTest {
        val vm = viewModel()
        assertThat(vm.uiState.value.autoFit).isTrue()

        vm.setAutoFit(false)
        assertThat(vm.uiState.value.autoFit).isFalse()
        assertThat(vm.uiState.value.hasChanges).isTrue()

        vm.undo()
        assertThat(vm.uiState.value.autoFit).isTrue()
        assertThat(vm.uiState.value.hasChanges).isFalse()
        vm.redo()
        assertThat(vm.uiState.value.autoFit).isFalse()
    }

    @Test
    fun autoFit_off_isSavedWithTheSticker() = runTest {
        val vm = viewModel()
        vm.setAutoFit(false)
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(EditorEvent.Saved)
        }
        assertThat(stickers.updates.single().second.autoFit).isFalse()
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun autoFit_isLoadedFromTheSticker() = runTest {
        packs.edit("p1") { p -> p.copy(stickers = p.stickers.map { it.copy(autoFit = false) }) }
        val vm = viewModel()
        assertThat(vm.uiState.value.autoFit).isFalse()
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun load_missingSticker_showsNotFound() = runTest {
        val vm = viewModel(id = "nope")
        assertThat(vm.uiState.value.notFound).isTrue()
        assertThat(vm.uiState.value.loading).isFalse()
    }

    @Test
    fun load_existingMask_isRestored() = runTest {
        stickers.masks["s1"] = AlphaMask(SIZE, SIZE)
        packs.edit("p1") { p -> p.copy(stickers = p.stickers.map { it.copy(keepBackground = false) }) }
        val vm = viewModel(autoRemove = true)
        assertThat(vm.uiState.value.mask!![0, 0]).isEqualTo(0)
        assertThat(vm.uiState.value.autoRemove).isTrue()
        // An existing mask is not overwritten by auto removal.
        assertThat(segmenter.segmentCalls).isEqualTo(0)
    }

    @Test
    fun openedFromPicker_keepsBackgroundUntilUserTurnsOnAutoRemove() = runTest {
        val vm = viewModel(autoRemove = true)
        val opened = vm.uiState.value
        assertThat(segmenter.segmentCalls).isEqualTo(0)
        assertThat(opened.autoRemove).isFalse()
        assertThat(opened.mask!!.isFullyOpaque).isTrue()
        assertThat(opened.canSave).isTrue()

        vm.setAutoRemove(true)
        val state = vm.uiState.value
        assertThat(segmenter.segmentCalls).isEqualTo(1)
        assertThat(state.autoRemove).isTrue()
        assertThat(state.autoStatus).isEqualTo(AutoRemoveStatus.Idle)
        assertThat(state.mask!![0, 0]).isEqualTo(255)
        assertThat(state.mask!![SIZE - 1, 0]).isEqualTo(0)
        assertThat(state.canUndo).isTrue()
        assertThat(state.canSave).isTrue()
    }

    @Test
    fun unsupported_disablesToggleButBrushWorks() = runTest {
        segmenter.availability = SegmentationAvailability.Unsupported
        val vm = viewModel(autoRemove = true)
        val state = vm.uiState.value
        assertThat(state.autoStatus).isEqualTo(AutoRemoveStatus.Unsupported)
        assertThat(state.canToggleAuto).isFalse()
        assertThat(state.canEdit).isTrue()
        vm.setAutoRemove(true)
        assertThat(segmenter.segmentCalls).isEqualTo(0)
    }

    @Test
    fun download_reportsProgressThenSegments() = runTest {
        segmenter.availability = SegmentationAvailability.NeedsDownload
        lateinit var vm: EditorViewModel
        val seen = mutableListOf<AutoRemoveStatus>()
        // Records the status the UI sees right after each progress callback.
        val recording = object : SubjectSegmenterGateway by segmenter {
            override suspend fun ensureModel(onProgress: (Float?) -> Unit): Boolean {
                seen += vm.uiState.value.autoStatus
                return segmenter.ensureModel { onProgress(it); seen += vm.uiState.value.autoStatus }
            }
        }
        vm = viewModel(gateway = recording)
        vm.setAutoRemove(true)
        assertThat(seen).containsExactly(
            AutoRemoveStatus.Checking,
            AutoRemoveStatus.Downloading(0.25f),
            AutoRemoveStatus.Downloading(1f),
        ).inOrder()
        assertThat(vm.uiState.value.autoStatus).isEqualTo(AutoRemoveStatus.Idle)
        assertThat(vm.uiState.value.autoRemove).isTrue()
        assertThat(segmenter.downloads).isEqualTo(1)
    }

    @Test
    fun downloadFailure_canRetry() = runTest {
        segmenter.availability = SegmentationAvailability.NeedsDownload
        segmenter.downloadSucceeds = false
        val vm = viewModel()
        vm.setAutoRemove(true)
        assertThat(vm.uiState.value.autoStatus).isEqualTo(AutoRemoveStatus.Failed)
        assertThat(vm.uiState.value.autoRemove).isFalse()

        segmenter.downloadSucceeds = true
        vm.retryAutoRemove()
        assertThat(vm.uiState.value.autoStatus).isEqualTo(AutoRemoveStatus.Idle)
        assertThat(vm.uiState.value.autoRemove).isTrue()
        assertThat(segmenter.downloads).isEqualTo(2)
    }

    @Test
    fun segmentationFailure_setsFailed() = runTest {
        segmenter.result = null
        val vm = viewModel()
        vm.setAutoRemove(true)
        assertThat(vm.uiState.value.autoStatus).isEqualTo(AutoRemoveStatus.Failed)
        assertThat(vm.uiState.value.mask!!.isFullyOpaque).isTrue()
    }

    @Test
    fun toggleOff_restoresOriginalBackground_andUndoBringsMaskBack() = runTest {
        val vm = viewModel(autoRemove = true)
        vm.setAutoRemove(true)
        vm.setAutoRemove(false)
        assertThat(vm.uiState.value.autoRemove).isFalse()
        assertThat(vm.uiState.value.mask!!.isFullyOpaque).isTrue()
        vm.undo()
        assertThat(vm.uiState.value.autoRemove).isTrue()
        assertThat(vm.uiState.value.mask!![SIZE - 1, 0]).isEqualTo(0)
    }

    @Test
    fun stroke_undoRedo() = runTest {
        val vm = viewModel()
        vm.setBrushMode(BrushMode.Erase)
        vm.setBrushRadius(4f)
        vm.strokeStart(MaskPoint(4f, 4f))
        vm.strokeMove(MaskPoint(10f, 4f))
        vm.strokeEnd()
        assertThat(vm.uiState.value.mask!![4, 4]).isEqualTo(0)
        assertThat(vm.uiState.value.mask!![10, 4]).isEqualTo(0)
        assertThat(vm.uiState.value.hasChanges).isTrue()

        vm.undo()
        assertThat(vm.uiState.value.mask!![4, 4]).isEqualTo(255)
        assertThat(vm.uiState.value.canRedo).isTrue()
        assertThat(vm.uiState.value.hasChanges).isFalse()

        vm.redo()
        assertThat(vm.uiState.value.mask!![4, 4]).isEqualTo(0)
        assertThat(vm.uiState.value.canRedo).isFalse()
    }

    @Test
    fun smartEdge_strokeStopsAtColorChange_andToleranceIsClamped() = runTest {
        // Left half red, right half blue.
        stickers.sources["s1"] = Bitmap.createBitmap(
            IntArray(SIZE * SIZE) { i -> if (i % SIZE < SIZE / 2) android.graphics.Color.RED else android.graphics.Color.BLUE },
            SIZE, SIZE, Bitmap.Config.ARGB_8888,
        )
        val vm = viewModel()
        vm.setBrushMode(BrushMode.Erase)
        vm.setBrushRadius(4f)
        vm.setBrushFeather(0f)
        vm.setSmartEdge(true)
        val mid = SIZE / 2f
        // Starts on red, then sweeps across into blue.
        vm.strokeStart(MaskPoint(mid - 3f, mid))
        vm.strokeMove(MaskPoint(mid + 3f, mid))
        vm.strokeEnd()
        val mask = vm.uiState.value.mask!!
        assertThat(mask[SIZE / 2 - 2, SIZE / 2]).isEqualTo(0)
        assertThat(mask[SIZE / 2 + 2, SIZE / 2]).isEqualTo(255)

        vm.setSmartTolerance(5f)
        assertThat(vm.uiState.value.brush.tolerance).isEqualTo(BrushSettings.MAX_TOLERANCE)
    }

    @Test
    fun strokeCancel_revertsWithoutHistory() = runTest {
        val vm = viewModel()
        vm.strokeStart(MaskPoint(8f, 8f))
        vm.strokeCancel()
        assertThat(vm.uiState.value.mask!!.isFullyOpaque).isTrue()
        assertThat(vm.uiState.value.canUndo).isFalse()
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun brushSettings_areClamped() = runTest {
        val vm = viewModel()
        vm.setBrushRadius(1000f)
        vm.setBrushFeather(-1f)
        assertThat(vm.uiState.value.brush.radius).isEqualTo(96f)
        assertThat(vm.uiState.value.brush.feather).isEqualTo(0f)
        vm.setPreview(PreviewBackground.Black)
        assertThat(vm.uiState.value.preview).isEqualTo(PreviewBackground.Black)
    }

    @Test
    fun save_success_storesMaskAndEmitsSaved() = runTest {
        val vm = viewModel(autoRemove = true)
        vm.setAutoRemove(true)
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(EditorEvent.Saved)
        }
        val (id, edit) = stickers.updates.single()
        assertThat(id).isEqualTo("s1")
        assertThat(edit.mask!![SIZE - 1, 0]).isEqualTo(0)
        assertThat(edit.keepBackground).isFalse()
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun autoRemove_playServicesThrows_failsWithDetailInsteadOfCrashing() = runTest {
        segmenter.availability = SegmentationAvailability.NeedsDownload
        segmenter.ensureError = IllegalStateException("API unavailable")

        val vm = viewModel(autoRemove = true)
        vm.setAutoRemove(true)

        val state = vm.uiState.value
        assertThat(state.autoStatus).isEqualTo(AutoRemoveStatus.Failed)
        assertThat(state.autoErrorDetail).contains("API unavailable")
        assertThat(state.canEdit).isTrue()
        assertThat(state.canSave).isTrue()
    }

    @Test
    fun save_newStickerWithoutEdits_isEnabledAndClosesWithoutRendering() = runTest {
        // No background removal on this phone: the picker's sticker is opened unchanged.
        segmenter.availability = SegmentationAvailability.Unsupported
        val vm = viewModel(autoRemove = true)
        assertThat(vm.uiState.value.hasChanges).isFalse()
        assertThat(vm.uiState.value.canSave).isTrue()

        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(EditorEvent.Saved)
        }
        assertThat(stickers.updates).isEmpty()
        assertThat(vm.uiState.value.canSave).isFalse()
    }

    @Test
    fun save_existingStickerWithoutEdits_isDisabled() = runTest {
        val vm = viewModel(autoRemove = false)
        assertThat(vm.uiState.value.canSave).isFalse()
    }

    @Test
    fun save_opaqueMask_isStoredAsNoMask() = runTest {
        stickers.masks["s1"] = AlphaMask(SIZE, SIZE)
        val vm = viewModel()
        vm.setAutoRemove(true)
        vm.setAutoRemove(false)
        vm.save()
        val (_, edit) = stickers.updates.single()
        assertThat(edit.mask).isNull()
        assertThat(edit.keepBackground).isTrue()
    }

    @Test
    fun save_tooLarge_showsError() = runTest {
        stickers.updateResult = UpdateStickerResult.TooLarge(smallestSize = 120_000, limitBytes = 100_000)
        val vm = viewModel(autoRemove = true)
        vm.setAutoRemove(true)
        vm.save()
        assertThat(vm.uiState.value.error).isEqualTo(EditorError.TooLarge(120_000, 100_000))
        assertThat(vm.uiState.value.saving).isFalse()
        assertThat(vm.uiState.value.hasChanges).isTrue()
        vm.dismissError()
        assertThat(vm.uiState.value.error).isNull()
    }

    @Test
    fun save_exception_showsSaveFailed() = runTest {
        stickers.updateError = IOException("disk full")
        val vm = viewModel(autoRemove = true)
        vm.setAutoRemove(true)
        vm.save()
        assertThat(vm.uiState.value.error).isEqualTo(EditorError.SaveFailed)
        assertThat(vm.uiState.value.saving).isFalse()
    }

    @Test
    fun close_withChanges_asksFirst() = runTest {
        val vm = viewModel(autoRemove = true)
        vm.setAutoRemove(true)
        vm.eventFlow.test {
            vm.requestClose()
            assertThat(vm.uiState.value.confirmDiscard).isTrue()
            expectNoEvents()
            vm.dismissDiscard()
            assertThat(vm.uiState.value.confirmDiscard).isFalse()
            vm.discardAndClose()
            assertThat(awaitItem()).isEqualTo(EditorEvent.Close)
        }
        assertThat(stickers.updates).isEmpty()
    }

    @Test
    fun close_withoutChanges_closesRightAway() = runTest {
        val vm = viewModel()
        vm.eventFlow.test {
            vm.requestClose()
            assertThat(awaitItem()).isEqualTo(EditorEvent.Close)
        }
    }

    @Test
    fun close_whileSaving_isIgnored_thenSavedCloses() = runTest {
        val gate = CompletableDeferred<Unit>()
        stickers.updateGate = gate
        val vm = viewModel(autoRemove = true)
        vm.setAutoRemove(true)
        vm.eventFlow.test {
            vm.save()
            assertThat(vm.uiState.value.saving).isTrue()
            vm.requestClose()
            vm.discardAndClose()
            assertThat(vm.uiState.value.confirmDiscard).isFalse()
            expectNoEvents()

            gate.complete(Unit)
            assertThat(awaitItem()).isEqualTo(EditorEvent.Saved)
            expectNoEvents()
        }
    }

    private companion object {
        const val SIZE = 16
    }
}
