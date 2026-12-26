package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.data.repository.AnimatedTiming
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.testing.FakeFontRepository
import com.ikanasinn.stikerin.core.testing.FakePackRepository
import com.ikanasinn.stikerin.core.testing.FakeSegmenter
import com.ikanasinn.stikerin.core.testing.FakeStickerRepository
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
import com.ikanasinn.stikerin.core.testing.testPack
import com.ikanasinn.stikerin.core.testing.testSticker
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EditorAnimationViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val source = StickerSource.Video("/anim_a1.video", trimStartMs = 0, trimEndMs = 4_000, fps = 15)
    private val packs = FakePackRepository(
        listOf(PackWithStickers(testPack("p1").copy(isAnimated = true), listOf(testSticker("a1").copy(source = source)))),
    )
    private val stickers = FakeStickerRepository(packs).apply {
        sources["a1"] = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    }
    private val segmenter = FakeSegmenter()
    private val previewer = FakeAnimationPreviewer()

    private fun viewModel(autoRemove: Boolean = true) = EditorViewModel(
        SavedStateHandle(mapOf(EditorViewModel.STICKER_ID_ARG to "a1", EditorViewModel.AUTO_REMOVE_ARG to autoRemove)),
        stickers,
        packs,
        segmenter,
        FakeFontRepository(),
        StickerRenderer(TypefaceResolver { Typeface.DEFAULT }),
        FakeLayerImageLoader(),
        previewer,
        main.dispatcher,
    )

    @Test
    fun load_opensAnimationTab_disablesMask_andNeverRemovesBackground() = runTest {
        val vm = viewModel(autoRemove = true)
        advanceUntilIdle()
        val state = vm.uiState.value
        assertThat(state.isAnimated).isTrue()
        assertThat(state.tab).isEqualTo(EditorTab.Animation)
        assertThat(state.timing).isEqualTo(AnimatedTiming(0, 4_000, 15))
        assertThat(state.animation!!.durationMs).isEqualTo(6_000)
        assertThat(state.animation!!.thumbnails).hasSize(8)
        assertThat(state.isTabEnabled(EditorTab.Mask)).isFalse()
        assertThat(state.canToggleAuto).isFalse()
        assertThat(segmenter.segmentCalls).isEqualTo(0)

        vm.selectTab(EditorTab.Mask)
        assertThat(vm.uiState.value.tab).isEqualTo(EditorTab.Animation)
    }

    @Test
    fun animatedSticker_cannotChangeAutoFit() = runTest {
        val vm = viewModel(autoRemove = false)
        advanceUntilIdle()
        val before = vm.uiState.value.autoFit

        vm.setAutoFit(!before)

        assertThat(vm.uiState.value.autoFit).isEqualTo(before)
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun staticSticker_hasNoAnimationTab() = runTest {
        stickers.sources["s1"] = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        packs.edit("p1") { it.copy(stickers = it.stickers + testSticker("s1")) }
        val vm = EditorViewModel(
            SavedStateHandle(mapOf(EditorViewModel.STICKER_ID_ARG to "s1")),
            stickers, packs, segmenter, FakeFontRepository(), StickerRenderer(TypefaceResolver { Typeface.DEFAULT }),
            FakeLayerImageLoader(), previewer, main.dispatcher,
        )
        advanceUntilIdle()
        assertThat(vm.uiState.value.isAnimated).isFalse()
        vm.selectTab(EditorTab.Animation)
        assertThat(vm.uiState.value.tab).isEqualTo(EditorTab.Mask)
    }

    @Test
    fun estimate_isDebounced_andFollowsTiming() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        // 4 s at 15 fps = 60 frames x 10 KB.
        assertThat(vm.uiState.value.animation!!.estimateBytes).isEqualTo(600_000)

        vm.editAnimation(AnimationEdit.Fps(10))
        assertThat(vm.uiState.value.animation!!.estimateBytes).isNull()
        advanceUntilIdle()
        assertThat(vm.uiState.value.animation!!.estimateBytes).isEqualTo(400_000)
        assertThat(previewer.estimates.last().fps).isEqualTo(10)
    }

    @Test
    fun trimDrag_isOneUndoStep_andClamped() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.editAnimation(AnimationEdit.Trim(500, 4_000))
        vm.editAnimation(AnimationEdit.Trim(1_000, 4_000))
        // The end handle is dragged past the source's end.
        vm.endEdit()
        vm.editAnimation(AnimationEdit.Trim(1_000, 9_000))
        assertThat(vm.uiState.value.timing).isEqualTo(AnimatedTiming(1_000, 6_000, 15))

        vm.undo()
        assertThat(vm.uiState.value.timing).isEqualTo(AnimatedTiming(1_000, 4_000, 15))
        vm.undo()
        assertThat(vm.uiState.value.timing).isEqualTo(AnimatedTiming(0, 4_000, 15))
        assertThat(vm.uiState.value.canUndo).isFalse()
    }

    @Test
    fun save_sendsTiming_andNoMask() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.editAnimation(AnimationEdit.Trim(1_000, 3_000))
        vm.editAnimation(AnimationEdit.Fps(20))
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(EditorEvent.Saved)
        }
        val edit = stickers.updates.single().second
        assertThat(edit.timing).isEqualTo(AnimatedTiming(1_000, 3_000, 20))
        assertThat(edit.mask).isNull()
        assertThat(vm.uiState.value.hasChanges).isFalse()
    }

    @Test
    fun playback_cyclesFrames_andStopsWhenTimingChanges() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.togglePlayback()
        runCurrent()
        val first = vm.uiState.value.playbackFrame
        assertThat(first).isNotNull()
        assertThat(vm.uiState.value.animation!!.playing).isTrue()
        // 3 frames over 4 s: each shows for about 1.3 s.
        advanceTimeBy(1_400)
        assertThat(vm.uiState.value.playbackFrame).isNotSameInstanceAs(first)
        assertThat(previewer.frameRequests.single().trimEndMs).isEqualTo(4_000)

        vm.editAnimation(AnimationEdit.Fps(10))
        assertThat(vm.uiState.value.playbackFrame).isNull()
        assertThat(vm.uiState.value.animation!!.playing).isFalse()
    }

    @Test
    fun playback_toggleStops() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.togglePlayback()
        runCurrent()
        vm.togglePlayback()
        assertThat(vm.uiState.value.playbackFrame).isNull()
        assertThat(vm.uiState.value.animation!!.playing).isFalse()
    }
}
