package com.ikanasinn.stikerin.core.sync

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.BackupSticker
import com.ikanasinn.stikerin.core.fonts.FontIds
import com.ikanasinn.stikerin.core.fonts.ImportedFont
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.model.TextAlign
import com.ikanasinn.stikerin.core.sync.api.ApiException
import com.ikanasinn.stikerin.core.sync.api.PackDto
import com.ikanasinn.stikerin.core.sync.api.StickerDto
import com.ikanasinn.stikerin.core.sync.engine.SyncEngine
import com.ikanasinn.stikerin.core.testing.FakeFontRepository
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SyncEngineTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val api = FakeStikerinApi()
    private val fonts = FakeFontRepository()
    private val cursors = FakeCursorStore()
    private lateinit var store: FakePackSyncStore
    private lateinit var engine: SyncEngine

    @Before
    fun setUp() {
        store = FakePackSyncStore(temp.newFolder("phone"))
        engine = SyncEngine(store, api, fonts, cursors, temp.newFolder("staging")) { "$it (konflik)" }
    }

    @Test
    fun newLocalPack_isUploadedWithItsFiles_andMarkedSynced() = runTest {
        store.edit(localPack("p1", "Kucing"))

        val report = engine.sync()

        assertThat(report.uploaded).isEqualTo(1)
        val remote = api.pack("p1")!!
        assertThat(remote.version).isEqualTo(1)
        assertThat(remote.stickers.single().sourceFileId).isNotNull()
        assertThat(remote.trayFileId).isNotNull()
        assertThat(store.syncStates().single().hasLocalChanges).isFalse()
    }

    @Test
    fun secondSync_uploadsNothingAgain() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        val uploads = api.uploads

        val report = engine.sync()

        assertThat(report.uploaded).isEqualTo(0)
        assertThat(report.downloaded).isEqualTo(0)
        assertThat(api.uploads).isEqualTo(uploads)
    }

    @Test
    fun editedPack_isUpdatedWithBaseVersion_reusingUnchangedFiles() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        val uploads = api.uploads

        store.edit(store.readPack("p1")!!.pack.copy(name = "Kucing 2"))
        engine.sync()

        assertThat(api.pack("p1")!!.name).isEqualTo("Kucing 2")
        assertThat(api.pack("p1")!!.version).isEqualTo(2)
        assertThat(api.uploads).isEqualTo(uploads)
    }

    @Test
    fun packFromAnotherPhone_isRestoredWithDownloadedFiles() = runTest {
        api.put(remotePack("r1", "Dari HP lain", version = 3))

        val report = engine.sync()

        assertThat(report.downloaded).isEqualTo(1)
        val local = store.readPack("r1")!!
        assertThat(local.state.remoteVersion).isEqualTo(3)
        assertThat(local.state.hasLocalChanges).isFalse()
        val source = local.pack.stickers.single().source as StickerSource.Image
        assertThat(File(source.path).readBytes()).isEqualTo(SOURCE_BYTES)
        assertThat(cursors.value).isNotNull()
        // Restored files are known to the server: nothing is uploaded back.
        assertThat(engine.sync().uploaded).isEqualTo(0)
        assertThat(api.uploads).isEqualTo(0)
    }

    @Test
    fun remoteChange_replacesUnchangedLocalPack() = runTest {
        store.edit(localPack("p1", "Lama"))
        engine.sync()
        val server = api.pack("p1")!!
        api.put(server.copy(name = "Baru dari HP lain", version = server.version + 1))

        engine.sync()

        assertThat(store.readPack("p1")!!.pack.name).isEqualTo("Baru dari HP lain")
        assertThat(store.packs.value).hasSize(1)
    }

    @Test
    fun changedOnBothSides_keepsServerCopyAndLocalAsConflictPack() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        val server = api.pack("p1")!!
        api.put(server.copy(name = "Kucing (HP lain)", version = server.version + 1))
        store.edit(store.readPack("p1")!!.pack.copy(author = "Diubah di sini"))

        val report = engine.sync()

        assertThat(report.conflicts).isEqualTo(1)
        assertThat(store.readPack("p1")!!.pack.name).isEqualTo("Kucing (HP lain)")
        val copy = store.packs.value.values.single { it.pack.id != "p1" }.pack
        assertThat(copy.name).isEqualTo("Kucing (konflik)")
        assertThat(copy.author).isEqualTo("Diubah di sini")
        // The copy is a new pack on the server.
        assertThat(api.pack(copy.id)).isNotNull()
    }

    @Test
    fun pushConflict_keepsBothVersions() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        // Another phone saves between this phone's pull and push: the cursor already covers it.
        val server = api.pack("p1")!!
        api.put(server.copy(name = "Kucing (HP lain)", version = server.version + 1))
        cursors.value = "999"
        store.edit(store.readPack("p1")!!.pack.copy(author = "Diubah di sini"))

        val report = engine.sync()

        assertThat(report.conflicts).isEqualTo(1)
        assertThat(store.readPack("p1")!!.pack.name).isEqualTo("Kucing (HP lain)")
        assertThat(store.packs.value.values.map { it.pack.name }).contains("Kucing (konflik)")
    }

    @Test
    fun localDelete_deletesOnServer() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        store.deleteOnPhone("p1")

        val report = engine.sync()

        assertThat(report.deleted).isEqualTo(1)
        assertThat(api.pack("p1")!!.utcDeletedDate).isNotNull()
        assertThat(store.deletedPackIds()).isEmpty()
    }

    @Test
    fun deletedOnAnotherPhone_isDeletedHere_unlessChangedHere() = runTest {
        store.edit(localPack("p1", "Tidak diubah"))
        store.edit(localPack("p2", "Diubah"))
        engine.sync()
        api.deletePack("p1")
        api.deletePack("p2")
        store.edit(store.readPack("p2")!!.pack.copy(author = "Baru"))

        engine.sync()

        assertThat(store.readPack("p1")).isNull()
        assertThat(store.readPack("p2")).isNull()
        val kept = store.packs.value.values.single().pack
        assertThat(kept.name).isEqualTo("Diubah")
        assertThat(kept.author).isEqualTo("Baru")
        assertThat(api.pack(kept.id)).isNotNull()
    }

    @Test
    fun brokenRemotePack_isCountedAndPulledAgainNextTime() = runTest {
        api.put(remotePack("r1", "Rusak", version = 1))
        store.failRestoreOf = "r1"

        val report = engine.sync()

        assertThat(report.failed).isEqualTo(1)
        assertThat(cursors.value).isNull()

        store.failRestoreOf = null
        engine.sync()
        assertThat(store.readPack("r1")).isNotNull()
    }

    @Test(expected = ApiException.QuotaExceeded::class)
    fun quotaFull_stopsTheSync() = runTest {
        store.edit(localPack("p1", "Kucing"))
        api.quotaFull = true

        engine.sync()
    }

    @Test
    fun importedFont_isBackedUpAndRestored() = runTest {
        val fontId = FontIds.imported("abc")
        val fontFile = File(temp.newFolder("fonts"), "user_abc.ttf").apply { writeBytes(FONT_BYTES) }
        fonts.imported[fontId] = ImportedFont("Kartun", fontFile)
        val pack = localPack("p1", "Teks")
        store.edit(pack.copy(stickers = pack.stickers.map { it.copy(layers = listOf(textLayer(fontId))) }))
        engine.sync()
        val uploaded = api.pack("p1")!!

        // Restore on a "new phone".
        val newPhone = FakePackSyncStore(temp.newFolder("phone2"))
        val newFonts = FakeFontRepository()
        SyncEngine(newPhone, api, newFonts, FakeCursorStore(), temp.newFolder("staging2")) { it }.sync()

        assertThat(uploaded.stickers.single().layers.toString()).contains("fontFileId")
        assertThat(newFonts.restored[fontId]).isEqualTo(FONT_BYTES)
        val layer = newPhone.readPack("p1")!!.pack.stickers.single().layers.single() as Layer.Text
        assertThat(layer.fontId).isEqualTo(fontId)
    }

    @Test
    fun localEditDuringRestore_isKept_andThePackIsLookedAtAgain() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        val server = api.pack("p1")!!
        api.put(server.copy(name = "Dari HP lain", version = server.version + 1))
        // The user edits the pack while the server's copy downloads.
        store.beforeApply = { id ->
            store.beforeApply = {}
            store.edit(store.readPack(id)!!.pack.copy(author = "Diubah saat sync"))
        }
        val cursorBefore = cursors.value

        engine.sync()

        // Not overwritten; the next sync sees both changes and keeps both.
        assertThat(store.readPack("p1")!!.pack.author).isEqualTo("Diubah saat sync")
        assertThat(cursors.value).isEqualTo(cursorBefore)
        val report = engine.sync()
        assertThat(report.conflicts).isEqualTo(1)
        assertThat(store.readPack("p1")!!.pack.name).isEqualTo("Dari HP lain")
        assertThat(store.packs.value.values.map { it.pack.author }).contains("Diubah saat sync")
    }

    @Test
    fun packDeletedDuringItsFirstUpload_isDeletedOnTheServerNextTime() = runTest {
        store.edit(localPack("p1", "Kucing"))
        api.duringCreate = { id -> store.deleteOnPhone(id) }

        engine.sync()
        assertThat(store.deletedPackIds()).containsExactly("p1")

        api.duringCreate = {}
        engine.sync()
        assertThat(api.pack("p1")!!.utcDeletedDate).isNotNull()
        // And it does not come back.
        engine.sync()
        assertThat(store.packs.value).isEmpty()
    }

    @Test
    fun lostAnswerToACreate_isRecognised_withoutAConflictCopy() = runTest {
        store.edit(localPack("p1", "Kucing"))
        api.loseSaveResponses = true
        assertThat(runCatching { engine.sync() }.exceptionOrNull()).isInstanceOf(java.io.IOException::class.java)
        assertThat(api.pack("p1")).isNotNull()

        api.loseSaveResponses = false
        val report = engine.sync()

        assertThat(report.conflicts).isEqualTo(0)
        assertThat(store.packs.value).hasSize(1)
        assertThat(store.syncStates().single().hasLocalChanges).isFalse()
        assertThat(store.syncStates().single().remoteVersion).isEqualTo(1)
    }

    @Test
    fun lostAnswerToAnUpdate_isRecognised_withoutAConflictCopy() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        store.edit(store.readPack("p1")!!.pack.copy(author = "Baru"))
        api.loseSaveResponses = true
        runCatching { engine.sync() }
        assertThat(api.pack("p1")!!.author).isEqualTo("Baru")

        api.loseSaveResponses = false
        val report = engine.sync()

        assertThat(report.conflicts).isEqualTo(0)
        assertThat(store.packs.value).hasSize(1)
        assertThat(store.syncStates().single().hasLocalChanges).isFalse()
    }

    @Test
    fun conflictWhoseServerCopyCannotBeApplied_neverPilesUpCopies() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        val server = api.pack("p1")!!
        api.put(server.copy(name = "Kucing (HP lain)", version = server.version + 1))
        store.edit(store.readPack("p1")!!.pack.copy(author = "Diubah di sini"))
        store.failRestoreOf = "p1"

        repeat(3) { engine.sync() }

        // Still only the original, with this phone's edit, waiting for a sync that can apply the server copy.
        assertThat(store.packs.value.keys).containsExactly("p1")
        assertThat(store.readPack("p1")!!.pack.author).isEqualTo("Diubah di sini")

        store.failRestoreOf = null
        val report = engine.sync()
        assertThat(report.conflicts).isEqualTo(1)
        assertThat(store.packs.value).hasSize(2)
    }

    @Test
    fun packMovedToANewId_keepsItsWhatsAppIdentifier() = runTest {
        store.edit(localPack("p1", "Kucing"))
        engine.sync()
        api.deletePack("p1")
        store.edit(store.readPack("p1")!!.pack.copy(author = "Baru"))

        engine.sync()

        val kept = store.packs.value.values.single()
        assertThat(kept.pack.id).isNotEqualTo("p1")
        assertThat(kept.whatsAppIdentifier).isEqualTo("p1")
    }

    @Test
    fun idTakenOnTheServer_movesThePackToANewIdKeepingItsWhatsAppIdentifier() = runTest {
        // E.g. synced to another account before: the id exists on this server as a deleted pack.
        api.put(remotePack("p1", "Lama", version = 2).copy(utcDeletedDate = "2026-01-01T00:00:00Z", stickers = emptyList()))
        cursors.value = "999"
        store.edit(localPack("p1", "Kucing"))

        val report = engine.sync()

        assertThat(report.conflicts).isEqualTo(1)
        val kept = store.packs.value.values.single()
        assertThat(kept.pack.name).isEqualTo("Kucing")
        assertThat(kept.whatsAppIdentifier).isEqualTo("p1")
        assertThat(api.pack(kept.pack.id)).isNotNull()
    }

    @Test
    fun remotePackWithUnreadableEffect_isCountedAsFailed_andTheRestStillSyncs() = runTest {
        val bad = remotePack("r1", "Baru", version = 1)
        api.put(bad.copy(stickers = bad.stickers.map { it.copy(effect = buildJsonObject { put("resolutionPx", "tinggi") }) }))
        api.put(remotePack("r2", "Bagus", version = 1))
        store.edit(localPack("p1", "Lokal"))

        val report = engine.sync()

        assertThat(report.failed).isEqualTo(1)
        assertThat(store.readPack("r1")).isNull()
        assertThat(store.readPack("r2")).isNotNull()
        assertThat(api.pack("p1")).isNotNull()
    }

    private fun localPack(id: String, name: String): BackupPack {
        val source = store.file("$id/src.png", SOURCE_BYTES)
        val tray = store.file("$id/tray.png", byteArrayOf(9, 9))
        return BackupPack(
            id = id,
            name = name,
            author = "Ana",
            isAnimated = false,
            trayPath = tray,
            stickers = listOf(
                BackupSticker(
                    id = "$id-s1",
                    emojis = listOf("😀"),
                    keepBackground = true,
                    source = StickerSource.Image(source),
                    maskPath = null,
                    layers = emptyList(),
                    effect = null,
                ),
            ),
        )
    }

    private fun remotePack(id: String, name: String, version: Int): PackDto {
        val source = api.addFile(SOURCE_BYTES)
        return PackDto(
            id = id,
            name = name,
            author = "Budi",
            isAnimated = false,
            trayFileId = null,
            version = version,
            stickers = listOf(
                StickerDto(
                    id = "$id-s1",
                    emojis = listOf("🔥"),
                    keepBackground = true,
                    sourceKind = "image",
                    sourceFileId = source,
                    layers = JsonArray(emptyList()),
                ),
            ),
        )
    }

    private fun textLayer(fontId: String) = Layer.Text(
        id = "t1", text = "anjay", fontId = fontId, sizeSp = 40f, colorArgb = -1, bold = false, allCaps = false,
        align = TextAlign.CENTER, letterSpacingEm = 0f, lineHeight = 1.2f, curveDeg = 0f,
        outline = null, shadow = null, background = null, x = 256f, y = 256f, scale = 1f, rotationDeg = 0f,
    )

    private companion object {
        val SOURCE_BYTES = ByteArray(64) { it.toByte() }
        val FONT_BYTES = ByteArray(32) { 5 }
    }
}
