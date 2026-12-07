package com.ikanasinn.stikerin.core.data

import android.graphics.Bitmap
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.BackupSticker
import com.ikanasinn.stikerin.core.data.sync.LocalChangedException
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

        syncStore.applyRemote(remote, remoteVersion = 7, remoteFiles = mapOf(source.path to RemoteFile("f1", "aa")), expectedVersion = null)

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
            expectedVersion = oldVersion,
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

        val error = runCatching { syncStore.applyRemote(remote, 1, emptyMap(), expectedVersion = null) }.exceptionOrNull()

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

        syncStore.applyRemote(remote, remoteVersion = 2, remoteFiles = emptyMap(), expectedVersion = 1)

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

    @Test
    fun applyRemote_afterALocalEdit_changesNothing() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val stickerId = addSticker(pack.id)
        val local = syncStore.readPack(pack.id)!!
        // The user adds a sticker while the server's copy downloads.
        val added = addSticker(pack.id)

        val error = runCatching {
            syncStore.applyRemote(
                local.pack.copy(name = "Dari server"),
                remoteVersion = 5,
                remoteFiles = emptyMap(),
                expectedVersion = local.state.version,
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(LocalChangedException::class.java)
        val now = packs.observePack(pack.id).first()!!
        assertThat(now.pack.name).isEqualTo("Kucing")
        assertThat(now.stickers.map { it.id }).containsExactly(stickerId, added).inOrder()
        assertThat(syncStore.syncStates().single().remoteVersion).isNull()
    }

    @Test
    fun applyRemote_afterALocalDelete_doesNotBringThePackBack() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        addSticker(pack.id)
        syncStore.markSynced(pack.id, localVersion = 2, remoteVersion = 1)
        val read = syncStore.readPack(pack.id)!!
        // What the sync downloaded: copies outside the pack, like the staging directory.
        val download = tempFolder.newFolder("download")
        val local = read.copy(
            pack = read.pack.copy(
                trayPath = null,
                stickers = read.pack.stickers.map { sticker ->
                    val source = sticker.source as StickerSource.Image
                    val copy = File(download, sticker.id).also { File(source.path).copyTo(it) }
                    sticker.copy(source = StickerSource.Image(copy.path))
                },
            ),
        )
        packs.deletePack(pack.id)

        val error = runCatching {
            syncStore.applyRemote(local.pack, remoteVersion = 2, remoteFiles = emptyMap(), expectedVersion = local.state.version)
        }.exceptionOrNull()
        assertThat(error).isInstanceOf(LocalChangedException::class.java)

        // Also when the sync saw no pack at all: the deletion is still waiting to be sent.
        val again = runCatching {
            syncStore.applyRemote(local.pack, remoteVersion = 2, remoteFiles = emptyMap(), expectedVersion = null)
        }.exceptionOrNull()
        assertThat(again).isInstanceOf(LocalChangedException::class.java)
        assertThat(packs.observePack(pack.id).first()).isNull()
        assertThat(syncStore.deletedPackIds()).containsExactly(pack.id)
    }

    @Test
    fun deleteLocal_afterALocalEdit_keepsThePack() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val seen = syncStore.syncStates().single().version
        packs.updatePackInfo(pack.id, "Kucing 2", "Ana")

        assertThat(runCatching { syncStore.deleteLocal(pack.id, seen) }.exceptionOrNull())
            .isInstanceOf(LocalChangedException::class.java)
        assertThat(packs.observePack(pack.id).first()).isNotNull()

        syncStore.deleteLocal(pack.id, syncStore.syncStates().single().version)
        assertThat(packs.observePack(pack.id).first()).isNull()
    }

    @Test
    fun markSynced_ofAPackDeletedDuringItsFirstUpload_marksItForDeletionOnTheServer() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        // Never on the server yet, so deleting it records nothing...
        packs.deletePack(pack.id)
        assertThat(syncStore.deletedPackIds()).isEmpty()

        // ...until the upload that was in flight comes back.
        syncStore.markSynced(pack.id, localVersion = 1, remoteVersion = 1)

        assertThat(syncStore.deletedPackIds()).containsExactly(pack.id)
    }

    @Test
    fun replaceWithCopy_keepsNameAndWhatsAppIdentifier_andRemovesTheOriginal() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        addSticker(pack.id)
        syncStore.markSynced(pack.id, localVersion = 2, remoteVersion = 4)
        val version = syncStore.syncStates().single().version

        val copyId = syncStore.replaceWithCopy(pack.id, version)

        assertThat(db.packDao().get(pack.id)).isNull()
        assertThat(syncStore.deletedPackIds()).isEmpty()
        val copy = db.packDao().get(copyId)!!
        assertThat(copy.name).isEqualTo("Kucing")
        assertThat(copy.whatsappIdentifier).isEqualTo(pack.id)
        assertThat(copy.remoteVersion).isNull()
        assertThat(packs.getPackByWhatsAppIdBlocking(pack.id)!!.pack.id).isEqualTo(copyId)
        assertThat(packs.getPackByWhatsAppIdBlocking(pack.id)!!.stickers).hasSize(1)
        assertThat(fileStore.packDir(pack.id).exists()).isFalse()
    }

    @Test
    fun replaceWithCopy_ofAMigratedPack_keepsItsOriginalWhatsAppIdentifier() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        db.packDao().update(db.packDao().get(pack.id)!!.copy(whatsappIdentifier = "lama"))

        val copyId = syncStore.replaceWithCopy(pack.id, expectedVersion = 1)

        assertThat(db.packDao().get(copyId)!!.whatsappIdentifier).isEqualTo("lama")
    }

    @Test
    fun replaceWithCopy_afterALocalEdit_changesNothing() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        packs.updatePackInfo(pack.id, "Kucing 2", "Ana")

        assertThat(runCatching { syncStore.replaceWithCopy(pack.id, expectedVersion = 1) }.exceptionOrNull())
            .isInstanceOf(LocalChangedException::class.java)
        assertThat(db.packDao().getAll().map { it.id }).containsExactly(pack.id)
    }

    @Test
    fun applyRemote_keepsTheTrayFollowingItsSticker_whenTheTrayIsUnchanged() = runTest(dispatcher) {
        val pack = packs.createPack("Kucing", "Ana")
        val stickerId = addSticker(pack.id)
        packs.setTrayIconFromSticker(pack.id, stickerId)
        val local = syncStore.readPack(pack.id)!!
        val trayPath = local.pack.trayPath!!
        syncStore.rememberRemoteFile(trayPath, RemoteFile("tray-1", "aa"))
        assertThat(db.packDao().get(pack.id)!!.trayStickerId).isEqualTo(stickerId)

        // The same tray file comes back from the server.
        syncStore.applyRemote(
            local.pack.copy(name = "Kucing 2"),
            remoteVersion = 2,
            remoteFiles = mapOf(trayPath to RemoteFile("tray-1", "aa")),
            expectedVersion = local.state.version,
        )
        assertThat(db.packDao().get(pack.id)!!.trayStickerId).isEqualTo(stickerId)

        // Another tray (changed on another phone): it no longer follows the sticker.
        val again = syncStore.readPack(pack.id)!!
        val otherTray = png(File(tempFolder.newFolder("download"), "t"), Color.GREEN)
        syncStore.applyRemote(
            again.pack.copy(trayPath = otherTray.path),
            remoteVersion = 3,
            remoteFiles = mapOf(otherTray.path to RemoteFile("tray-2", "bb")),
            expectedVersion = again.state.version,
        )
        assertThat(db.packDao().get(pack.id)!!.trayStickerId).isNull()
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
