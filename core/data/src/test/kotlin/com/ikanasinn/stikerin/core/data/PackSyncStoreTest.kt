package com.ikanasinn.stikerin.core.data

import android.graphics.Bitmap
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.BackupSticker
import com.ikanasinn.stikerin.core.data.sync.RemoteFile
import com.ikanasinn.stikerin.core.data.sync.RestoreException
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.StickerSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PackSyncStoreTest : RepositoryTestBase() {

    @Test
    fun newPack_hasLocalChangesUntilMarkedSynced() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        assertThat(syncStore.syncStates().single().hasLocalChanges).isTrue()

        syncStore.markSynced(pack.id, localVersion = 1, remoteVersion = 1)
        assertThat(syncStore.syncStates().single().hasLocalChanges).isFalse()

        packs.updatePackInfo(pack.id, "Kucing 2", "Ana")
        val state = syncStore.syncStates().single()
        assertThat(state.hasLocalChanges).isTrue()
        assertThat(state.remoteVersion).isEqualTo(1)
    }

    @Test
    fun readPack_returnsStickersInOrderWithTheirFiles() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val first = addSticker(pack.id)
        val second = addSticker(pack.id)

        val local = syncStore.readPack(pack.id)!!

        assertThat(local.pack.stickers.map { it.id }).containsExactly(first, second).inOrder()
        val source = local.pack.stickers[0].source as StickerSource.Image
        assertThat(File(source.path).isFile).isTrue()
        assertThat(local.pack.trayPath).isNotNull()
        assertThat(local.state.version).isEqualTo(3)
    }

    @Test
    fun deletePack_recordsTombstoneOnlyForPacksOnTheServer() = runTest(dispatcher) {
        val synced = packs.createPack("A", "B")
        val local = packs.createPack("C", "D")
        syncStore.markSynced(synced.id, localVersion = 1, remoteVersion = 4)

        packs.deletePack(synced.id)
        packs.deletePack(local.id)

        assertThat(syncStore.deletedPackIds()).containsExactly(synced.id)
        syncStore.forgetDeletedPack(synced.id)
        assertThat(syncStore.deletedPackIds()).isEmpty()
    }

    @Test
    fun applyRemote_createsPackRendersStickersAndRemembersFiles() = runTest(dispatcher) {
        val download = tempFolder.newFolder("download")
        val source = png(File(download, "a"), Color.RED)
        val tray = File(download, "t").apply { writeBytes(ByteArray(10) { 3 }) }
        val remote = BackupPack(
            id = "11111111-1111-1111-1111-111111111111",
            name = "Dari server",
            author = "Ana",
            isAnimated = false,
            trayPath = tray.path,
            stickers = listOf(sticker("22222222-2222-2222-2222-222222222222", source.path)),
        )

        syncStore.applyRemote(remote, remoteVersion = 7, remoteFiles = mapOf(source.path to RemoteFile("f1", "aa")))

        val restored = packs.observePack(remote.id).first()!!
        assertThat(restored.pack.name).isEqualTo("Dari server")
        assertThat(restored.stickers).hasSize(1)
        assertThat(File(restored.stickers[0].renderedPath!!).isFile).isTrue()
        assertThat(File(restored.pack.trayIconPath!!).readBytes()).isEqualTo(tray.readBytes())
        val state = syncStore.syncStates().single()
        assertThat(state.hasLocalChanges).isFalse()
        assertThat(state.remoteVersion).isEqualTo(7)
        val placed = (restored.stickers[0].source as StickerSource.Image).path
        assertThat(placed).isNotEqualTo(source.path)
        assertThat(syncStore.remoteFile(placed)).isEqualTo(RemoteFile("f1", "aa"))
    }

    @Test
    fun applyRemote_replacesExistingPackAndDeletesFilesOfRemovedStickers() = runTest(dispatcher) {
        val pack = packs.createPack("Lama", "Ana")
        val kept = addSticker(pack.id)
        val removed = addSticker(pack.id)
        val local = syncStore.readPack(pack.id)!!
        val removedSource = (local.pack.stickers[1].source as StickerSource.Image).path
        val oldVersion = local.state.version

        syncStore.applyRemote(
            local.pack.copy(name = "Baru", trayPath = null, stickers = local.pack.stickers.take(1)),
            remoteVersion = 3,
            remoteFiles = emptyMap(),
        )

        val restored = packs.observePack(pack.id).first()!!
        assertThat(restored.pack.name).isEqualTo("Baru")
        assertThat(restored.pack.version).isEqualTo(oldVersion + 1)
        assertThat(restored.stickers.map { it.id }).containsExactly(kept)
        assertThat(File(removedSource).exists()).isFalse()
        assertThat(db.stickerDao().get(removed)).isNull()
        // No tray from the server: made from the first sticker.
        assertThat(restored.pack.trayIconPath).isNotNull()
    }

    @Test
    fun applyRemote_withMissingFile_changesNothing() = runTest(dispatcher) {
        val remote = BackupPack(
            id = "33333333-3333-3333-3333-333333333333",
            name = "Rusak",
            author = "Ana",
            isAnimated = false,
            trayPath = null,
            stickers = listOf(sticker("44444444-4444-4444-4444-444444444444", "/does/not/exist.png")),
        )

        val error = runCatching { syncStore.applyRemote(remote, 1, emptyMap()) }.exceptionOrNull()

        assertThat(error).isInstanceOf(RestoreException::class.java)

        assertThat(packs.observePack(remote.id).first()).isNull()
        assertThat(fileStore.packDir(remote.id).list().orEmpty().toList()).isEmpty()
    }

    @Test
    fun copyAsNewPack_copiesFilesUnderNewIdsAsNeverSynced() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val sticker = addSticker(pack.id)
        syncStore.markSynced(pack.id, localVersion = 2, remoteVersion = 2)

        val copyId = syncStore.copyAsNewPack(pack.id, "Kucing (konflik)")!!

        val copy = packs.observePack(copyId).first()!!
        assertThat(copy.pack.name).isEqualTo("Kucing (konflik)")
        assertThat(copy.stickers).hasSize(1)
        assertThat(copy.stickers[0].id).isNotEqualTo(sticker)
        val copiedSource = (copy.stickers[0].source as StickerSource.Image).path
        assertThat(File(copiedSource).isFile).isTrue()
        assertThat(copiedSource).startsWith(fileStore.packDir(copyId).path)
        assertThat(File(copy.stickers[0].renderedPath!!).isFile).isTrue()
        val copyState = syncStore.syncStates().first { it.id == copyId }
        assertThat(copyState.syncedVersion).isNull()
        assertThat(copyState.remoteVersion).isNull()
    }

    @Test
    fun remoteFile_isForgottenWhenTheFileChanges() = runTest(dispatcher) {
        val file = File(tempFolder.newFolder("f"), "x").apply { writeBytes(ByteArray(5)) }
        syncStore.rememberRemoteFile(file.path, RemoteFile("id", "sha"))
        assertThat(syncStore.remoteFile(file.path)).isEqualTo(RemoteFile("id", "sha"))

        file.writeBytes(ByteArray(6))

        assertThat(syncStore.remoteFile(file.path)).isNull()
    }

    @Test
    fun resetSyncState_marksEveryPackNeverSynced() = runTest(dispatcher) {
        val pack = packs.createPack("A", "B")
        syncStore.markSynced(pack.id, 1, 1)
        packs.deletePack(packs.createPack("C", "D").id.also { syncStore.markSynced(it, 1, 1) })

        syncStore.resetSyncState()

        val state = syncStore.syncStates().single()
        assertThat(state.syncedVersion).isNull()
        assertThat(state.remoteVersion).isNull()
        assertThat(syncStore.deletedPackIds()).isEmpty()
    }

    @Test
    fun applyRemote_keepsTheWhatsAppIdentifierOfAnExistingPack() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        db.packDao().update(db.packDao().get(pack.id)!!.copy(whatsappIdentifier = "lama"))
        val source = png(File(tempFolder.newFolder("download"), "a"), Color.RED)
        val remote = BackupPack(
            id = pack.id,
            name = "Kucing 2",
            author = "Ana",
            isAnimated = false,
            trayPath = null,
            stickers = listOf(sticker("0193a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b", source.path)),
        )

        syncStore.applyRemote(remote, remoteVersion = 2, remoteFiles = emptyMap())

        val restored = packs.getPackByWhatsAppIdBlocking("lama")!!
        assertThat(restored.pack.id).isEqualTo(pack.id)
        assertThat(restored.pack.name).isEqualTo("Kucing 2")
    }

    @Test
    fun copyAsNewPack_givesEveryIdANewUuidV7AndItsOwnWhatsAppIdentifier() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val stickerId = addSticker(pack.id)
        db.packDao().update(db.packDao().get(pack.id)!!.copy(whatsappIdentifier = "lama"))

        val copyId = syncStore.copyAsNewPack(pack.id, "Kucing (konflik)")!!

        val copy = db.packDao().get(copyId)!!
        assertThat(Ids.isUuidV7(copyId)).isTrue()
        assertThat(copy.whatsappIdentifier).isNull()
        val copiedSticker = db.stickerDao().getForPack(copyId).single()
        assertThat(Ids.isUuidV7(copiedSticker.id)).isTrue()
        assertThat(copiedSticker.id).isNotEqualTo(stickerId)
    }

    private suspend fun addSticker(packId: String): String =
        (stickers.addStaticSticker(packId, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker.id

    private fun sticker(id: String, sourcePath: String) = BackupSticker(
        id = id,
        emojis = listOf("😀"),
        keepBackground = true,
        source = StickerSource.Image(sourcePath),
        maskPath = null,
        layers = emptyList(),
        effect = null,
    )

    private fun png(file: File, color: Int): File {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            .compress(Bitmap.CompressFormat.PNG, 100, out)
        file.writeBytes(out.toByteArray())
        return file
    }
}
