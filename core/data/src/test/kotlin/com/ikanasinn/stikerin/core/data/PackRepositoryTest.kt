package com.ikanasinn.stikerin.core.data

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PackRepositoryTest : RepositoryTestBase() {

    @Test
    fun createPack_isObservedWithVersion1AndNoStickers() = runTest(dispatcher) {
        packs.observePacks().test {
            assertThat(awaitItem()).isEmpty()
            val pack = packs.createPack("  Kucing Kos ", " Saya ")
            val list = awaitItem()
            assertThat(list).hasSize(1)
            assertThat(list[0].pack).isEqualTo(pack)
            assertThat(pack.name).isEqualTo("Kucing Kos")
            assertThat(pack.author).isEqualTo("Saya")
            assertThat(pack.version).isEqualTo(1)
            assertThat(pack.isAnimated).isFalse()
            assertThat(list[0].stickers).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun updatePackInfo_bumpsVersion() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        packs.updatePackInfo(pack.id, "Reaksi Kantor", "Tim")
        val updated = packs.observePack(pack.id).first()!!.pack
        assertThat(updated.name).isEqualTo("Reaksi Kantor")
        assertThat(updated.author).isEqualTo("Tim")
        assertThat(updated.version).isEqualTo(2)
    }

    @Test
    fun deletePack_removesRowsAndFiles() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val sticker = (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker
        val dir = fileStore.packDir(pack.id)
        assertThat(File(sticker.renderedPath!!).exists()).isTrue()

        packs.deletePack(pack.id)

        assertThat(packs.observePack(pack.id).first()).isNull()
        assertThat(db.stickerDao().getForPack(pack.id)).isEmpty()
        assertThat(dir.exists()).isFalse()
    }

    @Test
    fun setTrayIconFromSticker_writesTrayAndBumpsVersion() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        val sticker = (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker
        val before = packs.observePack(pack.id).first()!!.pack
        val trayCalls = trayMaker.calls

        assertThat(packs.setTrayIconFromSticker(pack.id, sticker.id)).isTrue()

        val after = packs.observePack(pack.id).first()!!.pack
        assertThat(trayMaker.calls).isEqualTo(trayCalls + 1)
        // The tray is written under a new name, and the previous file is removed after the commit.
        assertThat(after.trayIconPath).isNotEqualTo(before.trayIconPath)
        assertThat(File(after.trayIconPath!!).length()).isEqualTo(500)
        assertThat(File(before.trayIconPath!!).exists()).isFalse()
        assertThat(after.version).isEqualTo(before.version + 1)
    }

    @Test
    fun setTrayIconFromSticker_ofOtherPack_fails() = runTest(dispatcher) {
        val a = packs.createPack("A", "B")
        val b = packs.createPack("C", "D")
        val sticker = (stickers.addStaticSticker(a.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker
        assertThat(packs.setTrayIconFromSticker(b.id, sticker.id)).isFalse()
    }

    @Test
    fun blockingReads_returnStickersInOrder() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        repeat(3) { stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) }
        val blocking = packs.getPackByWhatsAppIdBlocking(pack.id)!!
        assertThat(blocking.stickers.map { it.order }).containsExactly(0, 1, 2).inOrder()
        assertThat(packs.getPacksBlocking()).hasSize(1)
        assertThat(packs.getPackByWhatsAppIdBlocking("missing")).isNull()
    }
}
