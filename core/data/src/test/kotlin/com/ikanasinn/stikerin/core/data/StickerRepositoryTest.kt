package com.ikanasinn.stikerin.core.data

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.OfflineStickerRepository
import com.ikanasinn.stikerin.core.database.RoomTransactionRunner
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.FitResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickerRepositoryTest : RepositoryTestBase() {

    @Test
    fun addStaticSticker_savesSourceAndWebp_setsDefaultTray_bumpsVersion() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")

        val result = stickers.addStaticSticker(pack.id, bitmap(), listOf("😀", "😂"))

        val sticker = (result as AddStickerResult.Success).sticker
        assertThat(sticker.order).isEqualTo(0)
        assertThat(sticker.emojis).containsExactly("😀", "😂").inOrder()
        assertThat(sticker.keepBackground).isTrue()
        assertThat(sticker.layers).isEmpty()
        val source = (sticker.source as StickerSource.Image).path
        assertThat(File(source).length()).isGreaterThan(0)
        assertThat(File(sticker.renderedPath!!).readBytes()).hasLength(2_000)

        val stored = packs.observePack(pack.id).first()!!
        assertThat(stored.stickers).containsExactly(sticker)
        assertThat(stored.pack.version).isEqualTo(2)
        assertThat(stored.pack.trayIconPath).isNotNull()
        assertThat(trayMaker.calls).isEqualTo(1)
    }

    @Test
    fun secondSticker_keepsExistingTray() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        stickers.addStaticSticker(pack.id, bitmap(), listOf("😀"))
        stickers.addStaticSticker(pack.id, bitmap(), listOf("😂"))
        assertThat(trayMaker.calls).isEqualTo(1)
        assertThat(packs.observePack(pack.id).first()!!.stickers.map { it.order }).containsExactly(0, 1).inOrder()
    }

    @Test
    fun addStaticSticker_whenEncoderCannotFit_returnsTooLargeAndStoresNothing() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        encoder.result = FitResult.TooLarge(smallestSize = 150_000, limitBytes = 102_400)

        val result = stickers.addStaticSticker(pack.id, bitmap(), listOf("😀"))

        assertThat(result).isEqualTo(AddStickerResult.TooLarge(150_000, 102_400))
        assertThat(packs.observePack(pack.id).first()!!.stickers).isEmpty()
        assertThat(fileStore.packDir(pack.id).listFiles().orEmpty()).isEmpty()
    }

    @Test
    fun addStaticSticker_rejectsMissingAndFullPacks() = runTest(dispatcher) {
        assertThat(stickers.addStaticSticker("missing", bitmap(), listOf("😀")))
            .isEqualTo(AddStickerResult.PackNotFound)

        val pack = packs.createPack("A", "B")
        repeat(30) { stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) }
        assertThat(stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")))
            .isEqualTo(AddStickerResult.PackFull)
    }

    @Test
    fun updateEmojis_persistsAndBumpsVersion() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val sticker = (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker
        val version = packs.observePack(pack.id).first()!!.pack.version

        stickers.updateEmojis(sticker.id, listOf("🔥", "👍"))

        val stored = packs.observePack(pack.id).first()!!
        assertThat(stored.stickers.single().emojis).containsExactly("🔥", "👍").inOrder()
        assertThat(stored.pack.version).isEqualTo(version + 1)
    }

    @Test
    fun deleteSticker_removesFilesAndCompactsOrder() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val added = List(3) {
            (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker
        }

        stickers.deleteSticker(added[1].id)

        val remaining = packs.observePack(pack.id).first()!!.stickers
        assertThat(remaining.map { it.id }).containsExactly(added[0].id, added[2].id).inOrder()
        assertThat(remaining.map { it.order }).containsExactly(0, 1).inOrder()
        assertThat(File(added[1].renderedPath!!).exists()).isFalse()
    }

    @Test
    fun reorder_persistsNewOrderAndBumpsVersion() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val ids = List(3) {
            (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker.id
        }
        val version = packs.observePack(pack.id).first()!!.pack.version

        stickers.reorder(pack.id, listOf(ids[2], ids[0], ids[1]))

        val stored = packs.observePack(pack.id).first()!!
        assertThat(stored.stickers.map { it.id }).containsExactly(ids[2], ids[0], ids[1]).inOrder()
        assertThat(stored.pack.version).isEqualTo(version + 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun reorder_withWrongIds_throws() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        stickers.addStaticSticker(pack.id, bitmap(), listOf("😀"))
        stickers.reorder(pack.id, listOf("other"))
    }

    @Test
    fun addStaticSticker_keepsPackChangesMadeWhileEncoding() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        encoder.duringEncode = { runBlocking { packs.updatePackInfo(pack.id, "Renamed", "C") } }

        stickers.addStaticSticker(pack.id, bitmap(), listOf("😀"))

        val stored = packs.observePack(pack.id).first()!!.pack
        assertThat(stored.name).isEqualTo("Renamed")
        assertThat(stored.author).isEqualTo("C")
        // Rename (+1) and the new sticker (+1) both count, nothing is rolled back.
        assertThat(stored.version).isEqualTo(3)
    }

    @Test
    fun addStaticSticker_packFilledWhileEncoding_isRejectedAndLeavesNoFiles() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        repeat(29) { stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) }
        val filesBefore = fileStore.packDir(pack.id).list()!!.toSet()
        encoder.duringEncode = {
            encoder.duringEncode = {}
            runBlocking { stickers.addStaticSticker(pack.id, bitmap(), listOf("😂")) }
        }

        val result = stickers.addStaticSticker(pack.id, bitmap(), listOf("😀"))

        assertThat(result).isEqualTo(AddStickerResult.PackFull)
        assertThat(packs.observePack(pack.id).first()!!.stickers).hasSize(30)
        // Only the concurrent sticker's two files were added.
        assertThat(fileStore.packDir(pack.id).list()!!.toSet() - filesBefore).hasSize(2)
    }

    @Test
    fun addStaticSticker_packDeletedWhileEncoding_returnsNotFound() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        encoder.duringEncode = { runBlocking { packs.deletePack(pack.id) } }

        val result = stickers.addStaticSticker(pack.id, bitmap(), listOf("😀"))

        assertThat(result).isEqualTo(AddStickerResult.PackNotFound)
        assertThat(fileStore.packDir(pack.id).listFiles().orEmpty()).isEmpty()
    }

    @Test
    fun setTrayIconFromSticker_bumpsVersionFromCurrentRow() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val sticker = (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker
        val before = packs.observePack(pack.id).first()!!.pack.version

        assertThat(packs.setTrayIconFromSticker(pack.id, sticker.id)).isTrue()

        assertThat(packs.observePack(pack.id).first()!!.pack.version).isEqualTo(before + 1)
    }

    /**
     * A real transaction runner that cancels [caller] as the transaction finishes, so the commit
     * succeeds but the caller resumes already cancelled.
     */
    private inner class CancelAfterCommitRunner : TransactionRunner {
        private val real = RoomTransactionRunner(db)
        var caller: Job? = null
        override suspend fun <T> run(block: suspend () -> T): T = real.run { block().also { caller?.cancel() } }
    }

    private fun repositoryWith(runner: TransactionRunner) = OfflineStickerRepository(
        db.packDao(), db.stickerDao(), fileStore, encoder, trayMaker, renderer, animated, runner, io, clock,
    )

    @Test
    fun addStaticSticker_cancelledRightAfterCommit_keepsStoredStickerFiles() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val runner = CancelAfterCommitRunner()
        val repo = repositoryWith(runner)

        val job = launch(start = CoroutineStart.LAZY) { repo.addStaticSticker(pack.id, bitmap(), listOf("😀")) }
        runner.caller = job
        job.start()
        job.join()

        val stored = packs.observePack(pack.id).first()!!.stickers.single()
        assertThat(File(stored.renderedPath!!).exists()).isTrue()
        assertThat(File((stored.source as StickerSource.Image).path).exists()).isTrue()
    }

    @Test
    fun deleteSticker_cancelledRightAfterCommit_stillDeletesFiles() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val sticker = (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker
        val runner = CancelAfterCommitRunner()
        val repo = repositoryWith(runner)

        val job = launch(start = CoroutineStart.LAZY) { repo.deleteSticker(sticker.id) }
        runner.caller = job
        job.start()
        job.join()

        assertThat(packs.observePack(pack.id).first()!!.stickers).isEmpty()
        assertThat(File(sticker.renderedPath!!).exists()).isFalse()
        assertThat(File((sticker.source as StickerSource.Image).path).exists()).isFalse()
    }
}
