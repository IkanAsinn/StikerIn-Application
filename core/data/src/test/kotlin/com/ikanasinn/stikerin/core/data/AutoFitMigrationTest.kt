package com.ikanasinn.stikerin.core.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.AutoFitMigration
import com.ikanasinn.stikerin.core.data.repository.StickerEdit
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.database.RoomTransactionRunner
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.webp.FitResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutoFitMigrationTest : RepositoryTestBase() {

    private fun TestScope.migration(
        transactions: TransactionRunner = RoomTransactionRunner(db),
        settings: String = "settings",
    ): AutoFitMigration {
        val dataStore: DataStore<Preferences> =
            PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tempFolder.root, "$settings.preferences_pb") }
        return AutoFitMigration(
            db.packDao(), db.stickerDao(), fileStore, renderer, encoder, trayMaker, transactions, dataStore, io,
        )
    }

    /** A red 100 px square in the middle of a transparent canvas. */
    private fun smallSubject(): Bitmap {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        for (y in 206 until 306) for (x in 206 until 306) bitmap.setPixel(x, y, Color.RED)
        return bitmap
    }

    private suspend fun addSticker(packId: String, image: Bitmap): String =
        (stickers.addStaticSticker(packId, image, listOf("😀")) as AddStickerResult.Success).sticker.id

    /** A sticker as an older app version left it: its render differs from what auto fit makes. */
    private suspend fun addOldSticker(packId: String, image: Bitmap = smallSubject()): String =
        addSticker(packId, image).also { makeRenderOld(it) }

    private suspend fun makeRenderOld(id: String) = File(renderOf(id)).writeBytes(OLD_RENDER)

    private suspend fun renderOf(id: String): String = db.stickerDao().get(id)!!.renderedPath!!

    private fun filesOf(packId: String): List<String> = fileStore.packDir(packId).listFiles()!!.map { it.path }

    @Test
    fun oldSmallSubject_isRenderedAgainZoomed_andTheTrayFollows() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addOldSticker(pack.id)
        val before = renderOf(id)
        val packBefore = db.packDao().get(pack.id)!!
        val trayCalls = trayMaker.calls

        assertThat(migration().run()).isEqualTo(1)

        val after = renderOf(id)
        assertThat(after).isNotEqualTo(before)
        assertThat(File(after).readBytes()).isNotEqualTo(OLD_RENDER)
        assertThat(File(before).exists()).isFalse()
        assertThat(encoder.lastBitmap!!.getPixel(40, 40)).isEqualTo(Color.RED)
        val packAfter = db.packDao().get(pack.id)!!
        // The first sticker is the tray icon, so the tray follows its new look.
        assertThat(packAfter.trayStickerId).isEqualTo(id)
        assertThat(trayMaker.calls).isEqualTo(trayCalls + 1)
        assertThat(packAfter.trayIconPath).isNotEqualTo(packBefore.trayIconPath)
        assertThat(File(packAfter.trayIconPath!!).isFile).isTrue()
        assertThat(File(packBefore.trayIconPath!!).exists()).isFalse()
    }

    @Test
    fun aPackGetsOneNewVersion_keepsItsDate_andStaysInSync() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        repeat(3) { addOldSticker(pack.id) }
        val before = db.packDao().get(pack.id)!!
        db.packDao().markSynced(pack.id, before.version, 4)

        assertThat(migration().run()).isEqualTo(3)

        val after = db.packDao().get(pack.id)!!
        assertThat(after.version).isEqualTo(before.version + 1)
        assertThat(after.updatedAt).isEqualTo(before.updatedAt)
        assertThat(after.syncedVersion).isEqualTo(after.version)
        assertThat(after.remoteVersion).isEqualTo(4)
    }

    @Test
    fun aPackWithUnsyncedChanges_staysUnsynced() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        addOldSticker(pack.id)
        val before = db.packDao().get(pack.id)!!
        db.packDao().markSynced(pack.id, before.version - 1, 4)

        assertThat(migration().run()).isEqualTo(1)

        assertThat(db.packDao().get(pack.id)!!.syncedVersion).isEqualTo(before.version - 1)
    }

    @Test
    fun alreadyZoomedSticker_isLeftAlone() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addSticker(pack.id, smallSubject())
        val before = renderOf(id)
        val packBefore = db.packDao().get(pack.id)!!

        assertThat(migration().run()).isEqualTo(0)

        assertThat(renderOf(id)).isEqualTo(before)
        assertThat(db.packDao().get(pack.id)).isEqualTo(packBefore)
    }

    @Test
    fun fullPicture_isLeftAlone() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addOldSticker(pack.id, bitmap(Color.BLUE))
        val before = renderOf(id)

        assertThat(migration().run()).isEqualTo(0)

        assertThat(renderOf(id)).isEqualTo(before)
    }

    @Test
    fun stickerWithAutoFitOff_isLeftAlone() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addSticker(pack.id, smallSubject())
        stickers.updateSticker(id, StickerEdit(mask = null, keepBackground = true, autoFit = false))
        makeRenderOld(id)
        val before = renderOf(id)

        assertThat(migration().run()).isEqualTo(0)

        assertThat(renderOf(id)).isEqualTo(before)
    }

    @Test
    fun onceDone_itNeverRunsAgain() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        addOldSticker(pack.id)
        val migration = migration()
        assertThat(migration.run()).isEqualTo(1)

        addOldSticker(pack.id)
        assertThat(migration.run()).isEqualTo(0)
    }

    @Test
    fun anInterruptedRun_onlyRendersWhatIsLeft() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val first = addOldSticker(pack.id)
        assertThat(migration().run()).isEqualTo(1)
        val firstRender = renderOf(first)
        addOldSticker(pack.id)

        // Separate settings: as if the process died before "done" was stored.
        assertThat(migration(settings = "fresh").run()).isEqualTo(1)

        assertThat(renderOf(first)).isEqualTo(firstRender)
    }

    @Test
    fun aStickerThatIsTooLarge_keepsItsRender() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addOldSticker(pack.id)
        val before = renderOf(id)
        encoder.result = FitResult.TooLarge(smallestSize = 150_000, limitBytes = 100_000)

        assertThat(migration().run()).isEqualTo(0)

        assertThat(renderOf(id)).isEqualTo(before)
        assertThat(File(before).isFile).isTrue()
    }

    @Test
    fun anUnexpectedFailure_isTriedAgainOnTheNextStart_andTheOthersStillMigrate() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        addOldSticker(pack.id)
        addOldSticker(pack.id)
        encoder.duringEncode = {
            encoder.duringEncode = {}
            throw IOException("once")
        }
        val migration = migration()

        assertThat(migration.run()).isEqualTo(1)
        assertThat(migration.run()).isEqualTo(1)
        assertThat(migration.run()).isEqualTo(0)
    }

    @Test
    fun itGivesUpAfterThreeFailedStarts() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        addOldSticker(pack.id)
        encoder.duringEncode = { throw IOException("always") }
        val migration = migration()
        repeat(3) { assertThat(migration.run()).isEqualTo(0) }

        encoder.duringEncode = {}
        assertThat(migration.run()).isEqualTo(0)
    }

    @Test
    fun aFailedCommit_keepsTheOldFilesAndRemovesTheNewOnes() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addOldSticker(pack.id)
        val render = renderOf(id)
        val packBefore = db.packDao().get(pack.id)!!
        val files = filesOf(pack.id)
        val room = RoomTransactionRunner(db)
        val failing = object : TransactionRunner {
            override suspend fun <T> run(block: suspend () -> T): T = room.run {
                block()
                throw IOException("disk full")
            }
        }

        assertThat(migration(failing).run()).isEqualTo(0)

        assertThat(renderOf(id)).isEqualTo(render)
        assertThat(db.packDao().get(pack.id)).isEqualTo(packBefore)
        assertThat(filesOf(pack.id)).containsExactlyElementsIn(files)
    }

    @Test
    fun aTrayPickedMeanwhile_isKept() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        addOldSticker(pack.id)
        val other = addSticker(pack.id, bitmap(Color.BLUE))
        encoder.duringEncode = {
            encoder.duringEncode = {}
            runBlocking { packs.setTrayIconFromSticker(pack.id, other) }
        }

        assertThat(migration().run()).isEqualTo(1)

        val after = db.packDao().get(pack.id)!!
        assertThat(after.trayStickerId).isEqualTo(other)
        assertThat(File(after.trayIconPath!!).isFile).isTrue()
        assertThat(filesOf(pack.id).filter { File(it).name.startsWith("tray") }).containsExactly(after.trayIconPath)
    }

    @Test
    fun aStickerWithAMissingLayerFile_isLeftAlone() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addSticker(pack.id, smallSubject())
        val layer = Layer.Image(
            id = "l1", path = "", maskPath = null, opacity = 1f, x = 256f, y = 256f, scale = 0.1f, rotationDeg = 0f,
        )
        stickers.updateSticker(
            id,
            StickerEdit(null, true, listOf(layer), mapOf("l1" to LayerImage(bitmap(Color.GREEN), null))),
        )
        makeRenderOld(id)
        val before = renderOf(id)
        assertThat(fileStore.layerImageFile(pack.id, id, "l1").delete()).isTrue()

        assertThat(migration().run()).isEqualTo(0)

        assertThat(renderOf(id)).isEqualTo(before)
    }

    private companion object {
        val OLD_RENDER = ByteArray(100) { 3 }
    }
}
