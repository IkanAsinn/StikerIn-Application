package com.ikanasinn.stikerin.feature.picker

import com.ikanasinn.stikerin.core.model.CropState
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.testing.FakePackRepository
import com.ikanasinn.stikerin.core.testing.FakeStickerRepository
import com.ikanasinn.stikerin.core.testing.FakeUserPreferences
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
import com.ikanasinn.stikerin.core.testing.testPack
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class NewStickerViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class FakeImageSource : StickerImageSource {
        var fail = false
        var renderError: Throwable? = null
        val renders = mutableListOf<CropState>()
        /** When set, [open] returns it instead of decoding a still image. */
        var animated: PickedMedia.Animated? = null
        override fun open(uri: Uri): PickedMedia = animated ?: PickedMedia.Still(decode(uri))

        val released = mutableListOf<File>()
        override fun release(file: File) {
            released += file
        }

        override fun decode(uri: Uri, maxSide: Int): Bitmap {
            if (fail) error("cannot decode")
            return Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888)
        }

        override fun render(source: Bitmap, crop: CropState, size: Int): Bitmap {
            renderError?.let { throw it }
            renders += crop
            return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        }
    }

    private val packs = FakePackRepository(listOf(PackWithStickers(testPack("p1"), emptyList())))
    private val stickers = FakeStickerRepository(packs)
    private val prefs = FakeUserPreferences(null)
    private val images = FakeImageSource()
    private val uri = Uri.parse("content://media/1")

    private fun viewModel(packId: String? = "p1") = NewStickerViewModel(
        SavedStateHandle(if (packId != null) mapOf(NewStickerViewModel.PACK_ID_ARG to packId) else emptyMap()),
        packs, stickers, prefs, images, main.dispatcher,
    )

    @Test
    fun pickImage_enablesSave_withoutEmoji() = runTest {
        val vm = viewModel()
        assertThat(vm.uiState.value.canSave).isFalse()
        vm.onImagePicked(uri)
        assertThat(vm.uiState.value.image!!.width).isEqualTo(1000)
        assertThat(vm.uiState.value.canSave).isTrue()
        vm.setEmojis(listOf("😀", "😂", "😡", "😴"))
        assertThat(vm.uiState.value.emojis).hasSize(3)
        assertThat(vm.uiState.value.canSave).isTrue()
        assertThat(vm.hasSource).isTrue()
    }

    @Test
    fun save_withoutEmoji_usesTheDefaultEmoji() = runTest {
        val vm = viewModel()
        vm.onImagePicked(uri)
        vm.save()
        assertThat(stickers.added.single().third).containsExactly(NewStickerViewModel.DEFAULT_EMOJI)
    }

    @Test
    fun save_keepsChosenEmojis() = runTest {
        val vm = viewModel()
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("😂"))
        vm.save()
        assertThat(stickers.added.single().third).containsExactly("😂")
    }

    @Test
    fun decodeFailure_setsError() = runTest {
        images.fail = true
        val vm = viewModel()
        vm.onImagePicked(uri)
        assertThat(vm.uiState.value.error).isEqualTo(NewStickerError.Decode)
        assertThat(vm.uiState.value.image).isNull()
    }

    @Test
    fun fitAndFill_changeCrop() = runTest {
        val vm = viewModel()
        vm.onImagePicked(uri)
        vm.fit()
        assertThat(vm.uiState.value.crop.zoom).isEqualTo(0.5f)
        vm.fill()
        assertThat(vm.uiState.value.crop).isEqualTo(CropState())
    }

    @Test
    fun save_withTargetPack_rendersCropAndEmitsSaved() = runTest {
        val vm = viewModel("p1")
        vm.onImagePicked(uri)
        vm.onGesture(0f, 0f, 0.1f, 0f, 1.5f)
        vm.setEmojis(listOf("🔥"))
        val crop = vm.uiState.value.crop
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(NewStickerEvent.Saved("p1", "s1"))
        }
        assertThat(images.renders).containsExactly(crop)
        assertThat(stickers.added.single().third).containsExactly("🔥")
        assertThat(stickers.added.single().second.width).isEqualTo(512)
    }

    @Test
    fun save_withoutTarget_asksForPack_thenCreatesPack() = runTest {
        val vm = viewModel(packId = null)
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("😀"))
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(NewStickerEvent.ChoosePack)
            vm.createPackAndSave("Baru", "Tim")
            val saved = awaitItem() as NewStickerEvent.Saved
            assertThat(packs.packs.value.first { it.pack.id == saved.packId }.stickers).hasSize(1)
        }
    }

    @Test
    fun packChoices_excludeFullPacks() = runTest {
        val vm = viewModel()
        vm.packChoices.test {
            assertThat(awaitItem().map { it.id }).containsExactly("p1")
            packs.edit("p1") { p -> p.copy(stickers = List(30) { com.ikanasinn.stikerin.core.testing.testSticker("s$it") }) }
            assertThat(awaitItem()).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun pickVideo() {
        images.animated = PickedMedia.Animated(
            File("/cache/source.video"), isGif = false, firstFrame = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888), durationMs = 12_000,
        )
    }

    @Test
    fun pickVideo_showsFirstFrame_andSavesAsAnimatedWithCrop() = runTest {
        packs.packs.value = listOf(PackWithStickers(testPack("p1").copy(isAnimated = true), emptyList()))
        pickVideo()
        val vm = viewModel("p1")
        vm.onImagePicked(uri)
        assertThat(vm.uiState.value.isAnimated).isTrue()
        assertThat(vm.uiState.value.image!!.width).isEqualTo(640)
        vm.onGesture(0f, 0f, 0.1f, 0f, 1.5f)
        vm.setEmojis(listOf("🔥"))
        val crop = vm.uiState.value.crop
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(NewStickerEvent.Saved("p1", "a1"))
        }
        val added = stickers.addedAnimated.single()
        assertThat(added.file).isEqualTo(File("/cache/source.video"))
        assertThat(added.isGif).isFalse()
        assertThat(added.crop).isEqualTo(crop)
        assertThat(stickers.added).isEmpty()
        assertThat(images.renders).isEmpty()
    }

    @Test
    fun failedRePick_dropsThePreviousPick_andReleasesItsCopy() = runTest {
        pickVideo()
        val vm = viewModel("p1")
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("🔥"))
        assertThat(vm.uiState.value.canSave).isTrue()

        images.animated = null
        images.fail = true
        vm.onImagePicked(Uri.parse("content://media/2"))

        val state = vm.uiState.value
        assertThat(state.error).isEqualTo(NewStickerError.Decode)
        assertThat(state.image).isNull()
        assertThat(state.animated).isNull()
        assertThat(state.canSave).isFalse()
        assertThat(images.released).containsExactly(File("/cache/source.video"))
    }

    @Test
    fun pickWhileSaving_isIgnored_andKeepsTheSavedUri() = runTest {
        val handle = SavedStateHandle(mapOf(NewStickerViewModel.PACK_ID_ARG to "p1"))
        val vm = NewStickerViewModel(handle, packs, stickers, prefs, images, main.dispatcher)
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("🔥"))
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        stickers.addGate = gate
        vm.save()
        assertThat(vm.uiState.value.saving).isTrue()

        pickVideo()
        vm.onImagePicked(Uri.parse("content://media/2"))

        assertThat(vm.uiState.value.isAnimated).isFalse()
        assertThat(handle.get<String>("sourceUri")).isEqualTo(uri.toString())
        gate.complete(Unit)
        assertThat(stickers.added).hasSize(1)
    }

    @Test
    fun rePick_releasesTheReplacedCopy_only() = runTest {
        pickVideo()
        val vm = viewModel("p1")
        vm.onImagePicked(uri)
        images.animated = images.animated!!.copy(file = File("/cache/second.video"))

        vm.onImagePicked(Uri.parse("content://media/2"))

        assertThat(vm.uiState.value.animated!!.file).isEqualTo(File("/cache/second.video"))
        assertThat(images.released).containsExactly(File("/cache/source.video"))
    }

    @Test
    fun packChoices_followPickedKind_andNewPackIsAnimated() = runTest {
        packs.packs.value = listOf(
            PackWithStickers(testPack("p1"), emptyList()),
            PackWithStickers(testPack("anim").copy(isAnimated = true), emptyList()),
        )
        pickVideo()
        val vm = viewModel(packId = null)
        vm.packChoices.test {
            assertThat(awaitItem().map { it.id }).containsExactly("p1")
            vm.onImagePicked(uri)
            assertThat(awaitItem().map { it.id }).containsExactly("anim")
            cancelAndIgnoreRemainingEvents()
        }
        vm.setEmojis(listOf("😀"))
        vm.createPackAndSave("Baru", "Tim")
        assertThat(packs.packs.value.last().pack.isAnimated).isTrue()
        assertThat(stickers.addedAnimated).hasSize(1)
    }

    @Test
    fun repositoryError_isShown() = runTest {
        stickers.addResult = AddStickerResult.TooLarge(150_000, 102_400)
        val vm = viewModel()
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("😀"))
        vm.saveTo("p1")
        assertThat(vm.uiState.value.error).isEqualTo(NewStickerError.TooLarge(150_000, 102_400))
        assertThat(vm.uiState.value.saving).isFalse()
    }

    @Test
    fun saveThrowing_showsSaveFailed_insteadOfCrashing() = runTest {
        stickers.addError = java.io.IOException("No space left on device")
        val vm = viewModel()
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("😀"))
        vm.eventFlow.test {
            vm.saveTo("p1")
            expectNoEvents()
        }
        assertThat(vm.uiState.value.error).isEqualTo(NewStickerError.SaveFailed)
        assertThat(vm.uiState.value.saving).isFalse()
        assertThat(vm.uiState.value.canSave).isTrue()
    }

    @Test
    fun renderOutOfMemory_showsSaveFailed() = runTest {
        images.renderError = OutOfMemoryError()
        val vm = viewModel()
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("😀"))
        vm.saveTo("p1")
        assertThat(vm.uiState.value.error).isEqualTo(NewStickerError.SaveFailed)
        assertThat(stickers.added).isEmpty()
    }

    @Test
    fun createPackAndSave_failure_thenRetry_reusesCreatedPack() = runTest {
        stickers.addError = java.io.IOException("disk full")
        val vm = viewModel(packId = null)
        vm.onImagePicked(uri)
        vm.setEmojis(listOf("😀"))
        vm.createPackAndSave("Baru", "Tim")
        assertThat(vm.uiState.value.error).isEqualTo(NewStickerError.SaveFailed)
        val created = vm.uiState.value.targetPackId!!

        stickers.addError = null
        vm.eventFlow.test {
            vm.save()
            assertThat(awaitItem()).isEqualTo(NewStickerEvent.Saved(created, "s2"))
        }
        assertThat(packs.packs.value.count { it.pack.name == "Baru" }).isEqualTo(1)
    }
}
