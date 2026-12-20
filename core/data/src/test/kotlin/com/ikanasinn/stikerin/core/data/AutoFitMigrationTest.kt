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
import com.ikanasinn.stikerin.core.database.RoomTransactionRunner
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutoFitMigrationTest : RepositoryTestBase() {

    private fun TestScope.migration(): AutoFitMigration {
        val dataStore: DataStore<Preferences> =
            PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tempFolder.root, "settings.preferences_pb") }
        return AutoFitMigration(
            db.packDao(), db.stickerDao(), fileStore, renderer, encoder, trayMaker, RoomTransactionRunner(db), dataStore, clock, io,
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

    @Test
    fun smallSubject_isRenderedAgainZoomed_andThePackGetsANewVersion() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addSticker(pack.id, smallSubject())
        val before = db.stickerDao().get(id)!!
        val packBefore = db.packDao().get(pack.id)!!
        val trayCalls = trayMaker.calls

        assertThat(migration().run()).isEqualTo(1)

        val after = db.stickerDao().get(id)!!
        assertThat(after.renderedPath).isNotEqualTo(before.renderedPath)
        assertThat(File(after.renderedPath!!).isFile).isTrue()
        assertThat(File(before.renderedPath!!).exists()).isFalse()
        assertThat(encoder.lastBitmap!!.getPixel(40, 40)).isEqualTo(Color.RED)
        val packAfter = db.packDao().get(pack.id)!!
        assertThat(packAfter.version).isGreaterThan(packBefore.version)
        // The first sticker is the tray icon, so the tray follows its new look.
        assertThat(packAfter.trayStickerId).isEqualTo(id)
        assertThat(trayMaker.calls).isEqualTo(trayCalls + 1)
        assertThat(packAfter.trayIconPath).isNotEqualTo(packBefore.trayIconPath)
        assertThat(File(packAfter.trayIconPath!!).isFile).isTrue()
    }

    @Test
    fun fullPicture_isLeftAlone() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addSticker(pack.id, bitmap(Color.BLUE))
        val before = db.stickerDao().get(id)!!
        val version = db.packDao().get(pack.id)!!.version

        assertThat(migration().run()).isEqualTo(0)

        assertThat(db.stickerDao().get(id)!!.renderedPath).isEqualTo(before.renderedPath)
        assertThat(db.packDao().get(pack.id)!!.version).isEqualTo(version)
    }

    @Test
    fun stickerWithAutoFitOff_isLeftAlone() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addSticker(pack.id, smallSubject())
        stickers.updateSticker(id, StickerEdit(mask = null, keepBackground = true, autoFit = false))
        val before = db.stickerDao().get(id)!!
        assertThat(before.autoFit).isFalse()

        assertThat(migration().run()).isEqualTo(0)

        assertThat(db.stickerDao().get(id)!!.renderedPath).isEqualTo(before.renderedPath)
    }

    @Test
    fun itRunsOnlyOnce() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val id = addSticker(pack.id, smallSubject())
        val migration = migration()

        assertThat(migration.run()).isEqualTo(1)
        val rendered = db.stickerDao().get(id)!!.renderedPath
        assertThat(migration.run()).isEqualTo(0)

        assertThat(db.stickerDao().get(id)!!.renderedPath).isEqualTo(rendered)
    }

    @Test
    fun aStickerThatDoesNotFit_keepsItsRender_andTheOthersStillMigrate() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val first = addSticker(pack.id, smallSubject())
        val second = addSticker(pack.id, smallSubject())
        val firstRender = db.stickerDao().get(first)!!.renderedPath
        val secondRender = db.stickerDao().get(second)!!.renderedPath
        encoder.result = com.ikanasinn.stikerin.core.webp.FitResult.TooLarge(smallestSize = 150_000, limitBytes = 100_000)

        assertThat(migration().run()).isEqualTo(0)

        assertThat(db.stickerDao().get(first)!!.renderedPath).isEqualTo(firstRender)
        assertThat(db.stickerDao().get(second)!!.renderedPath).isEqualTo(secondRender)
    }
}
