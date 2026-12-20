package com.ikanasinn.stikerin.core.data.sync

import android.graphics.Bitmap
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.AnimatedStickerRenderer
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.data.repository.Clock
import com.ikanasinn.stikerin.core.data.repository.PackCopier
import com.ikanasinn.stikerin.core.data.repository.StickerBitmaps
import com.ikanasinn.stikerin.core.data.repository.toEntity
import com.ikanasinn.stikerin.core.data.repository.toModel
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.dao.SyncDao
import com.ikanasinn.stikerin.core.database.entity.DeletedPackEntity
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity
import com.ikanasinn.stikerin.core.database.entity.SyncFileEntity
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.AnimatedFitResult
import com.ikanasinn.stikerin.core.webp.FitResult
import com.ikanasinn.stikerin.core.webp.StaticStickerEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/** A pack from the server that cannot be shown on this phone (a missing file, or it does not fit WhatsApp's limits). */
class RestoreException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * The pack changed on this phone (edited, deleted or created) while the sync was working on it,
 * so the sync's change was not applied. The next sync looks at the pack again.
 */
class LocalChangedException(packId: String) : Exception("Pack $packId changed on this phone during the sync")

/** The local side of the backup sync: what to upload, and applying what the server has. */
interface PackSyncStore {
    fun observeSyncStates(): Flow<List<PackSyncState>>

    /** Packs changed or deleted on this phone that the server does not have yet. */
    fun observePendingChangeCount(): Flow<Int>

    suspend fun syncStates(): List<PackSyncState>

    /** The pack as it is now, or null when it no longer exists. */
    suspend fun readPack(id: String): LocalBackupPack?

    /**
     * Records that [localVersion] of the pack is on the server as [remoteVersion]. If the pack was
     * deleted on this phone meanwhile, it is marked for deletion on the server instead.
     */
    suspend fun markSynced(id: String, localVersion: Int, remoteVersion: Int)

    /** Packs deleted on this phone that the server still has. */
    suspend fun deletedPackIds(): List<String>

    suspend fun forgetDeletedPack(id: String)

    /**
     * Makes the local pack exactly the server's copy, creating it if needed. Its stickers are
     * rendered again from the sources. [pack]'s files are copied into the pack; [remoteFiles]
     * (by path in [pack]) are remembered so they are not uploaded again.
     *
     * [expectedVersion] is the local version the sync decided on (null = the pack did not exist
     * here). If the pack changed since, nothing is applied and [LocalChangedException] is thrown.
     */
    suspend fun applyRemote(
        pack: BackupPack,
        remoteVersion: Int,
        remoteFiles: Map<String, RemoteFile>,
        expectedVersion: Int?,
    )

    /**
     * Deletes the pack on this phone only (it was deleted on another phone). Throws
     * [LocalChangedException] if its version is no longer [expectedVersion].
     */
    suspend fun deleteLocal(id: String, expectedVersion: Int)

    /**
     * Copies the pack under a new id and [name], as a pack the server has never seen; its version
     * is 1 and WhatsApp sees it as a new pack. Returns its id, or null if the pack is gone.
     */
    suspend fun copyAsNewPack(id: String, name: String): String?

    /**
     * Moves the pack to a new id the server has never seen, in one step: the copy keeps the name
     * and the identifier WhatsApp knows the pack by, and the original is removed. Used when the
     * server can no longer take the pack under its id. Throws [LocalChangedException] if its
     * version is no longer [expectedVersion].
     */
    suspend fun replaceWithCopy(id: String, expectedVersion: Int): String

    /** The server copy of the file at [path], if it was uploaded and has not changed since. */
    suspend fun remoteFile(path: String): RemoteFile?

    suspend fun rememberRemoteFile(path: String, file: RemoteFile)

    /** Forgets the server entirely: every pack counts as never synced. */
    suspend fun resetSyncState()
}

class OfflinePackSyncStore @Inject constructor(
    private val packDao: PackDao,
    private val stickerDao: StickerDao,
    private val syncDao: SyncDao,
    private val fileStore: FileStore,
    private val encoder: StaticStickerEncoder,
    private val trayIconMaker: TrayIconMaker,
    private val renderer: StickerRenderer,
    private val animated: AnimatedStickerRenderer,
    private val transactions: TransactionRunner,
    @IoDispatcher private val io: CoroutineDispatcher,
    private val clock: Clock,
) : PackSyncStore {

    override fun observeSyncStates(): Flow<List<PackSyncState>> =
        packDao.observeSyncStates().map { rows ->
            rows.map { PackSyncState(it.id, it.version, it.syncedVersion, it.remoteVersion) }
        }

    override fun observePendingChangeCount(): Flow<Int> =
        combine(observeSyncStates(), syncDao.observeDeletedPackCount()) { states, deleted ->
            states.count { it.hasLocalChanges } + deleted
        }

    override suspend fun syncStates(): List<PackSyncState> = withContext(io) {
        packDao.getAll().map { it.toSyncState() }
    }

    override suspend fun readPack(id: String): LocalBackupPack? = withContext(io) {
        // One transaction, so the stickers match the version that is recorded as synced.
        transactions.run {
            val pack = packDao.get(id) ?: return@run null
            val stickers = stickerDao.getForPack(id).map { it.toModel() }
            LocalBackupPack(
                pack = BackupPack(
                    id = pack.id,
                    name = pack.name,
                    author = pack.author,
                    isAnimated = pack.isAnimated,
                    trayPath = pack.trayIconPath,
                    stickers = stickers.map { sticker ->
                        BackupSticker(
                            id = sticker.id,
                            emojis = sticker.emojis,
                            keepBackground = sticker.keepBackground,
                            source = sticker.source,
                            maskPath = sticker.maskPath,
                            layers = sticker.layers,
                            effect = sticker.effect,
                            autoFit = sticker.autoFit,
                        )
                    },
                ),
                state = pack.toSyncState(),
            )
        }
    }

    override suspend fun markSynced(id: String, localVersion: Int, remoteVersion: Int) = withContext(io) {
        transactions.run {
            if (packDao.markSynced(id, localVersion, remoteVersion) == 0) {
                // Deleted on this phone while it was being uploaded for the first time.
                syncDao.insertDeletedPack(DeletedPackEntity(id))
            }
        }
    }

    override suspend fun deletedPackIds(): List<String> = withContext(io) {
        syncDao.getDeletedPacks().map { it.id }
    }

    override suspend fun forgetDeletedPack(id: String) = withContext(io) {
        syncDao.deleteDeletedPack(id)
    }

    override suspend fun applyRemote(
        pack: BackupPack,
        remoteVersion: Int,
        remoteFiles: Map<String, RemoteFile>,
        expectedVersion: Int?,
    ) = withContext(io) {
        val packId = pack.id
        val revision = fileStore.newRevision()
        // Files this call created; removed again if nothing is committed.
        val created = mutableListOf<File>()
        val remembered = mutableListOf<Pair<File, RemoteFile>>()

        fun place(from: String, target: File): File {
            val source = File(from)
            if (!source.isFile) throw RestoreException("Missing file for pack $packId")
            if (source.canonicalPath != target.canonicalPath) {
                // Sources and layer images never change for an id, so an existing one is reused.
                if (!target.isFile) {
                    fileStore.copyAtomically(source, target)
                    created += target
                }
            }
            remoteFiles[from]?.let { remembered += target to it }
            return target
        }

        var committed = false
        var stale: List<String?> = emptyList()
        var removedStickerIds: List<String> = emptyList()
        var trayImage: Bitmap? = null
        try {
            val stickers = pack.stickers.mapIndexed { index, item ->
                val source = when (val src = item.source) {
                    is StickerSource.Image -> src.copy(path = place(src.path, fileStore.stickerSourceFile(packId, item.id)).path)
                    is StickerSource.Gif -> src.copy(path = place(src.path, fileStore.animatedSourceFile(packId, item.id, isGif = true)).path)
                    is StickerSource.Video -> src.copy(path = place(src.path, fileStore.animatedSourceFile(packId, item.id, isGif = false)).path)
                }
                val maskPath = item.maskPath
                    ?.takeIf { source is StickerSource.Image }
                    ?.let { place(it, fileStore.stickerMaskFile(packId, item.id, revision)).path }
                val layers = item.layers.map { layer ->
                    if (layer !is Layer.Image) return@map layer
                    layer.copy(
                        path = place(layer.path, fileStore.layerImageFile(packId, item.id, layer.id)).path,
                        maskPath = layer.maskPath?.let {
                            place(it, fileStore.layerMaskFile(packId, item.id, layer.id, revision)).path
                        },
                    )
                }
                val rendered = render(source, maskPath, layers, item)
                if (index == 0) trayImage = rendered.image
                val webpFile = fileStore.stickerWebpFile(packId, item.id, revision)
                fileStore.writeAtomically(webpFile, rendered.webp)
                created += webpFile
                Sticker(
                    id = item.id,
                    packId = packId,
                    order = index,
                    source = source,
                    maskPath = maskPath,
                    keepBackground = item.keepBackground || source is StickerSource.Animated,
                    layers = layers,
                    emojis = item.emojis,
                    effect = item.effect,
                    renderedPath = webpFile.path,
                    autoFit = item.autoFit && source is StickerSource.Image,
                )
            }
            val tray: File? = pack.trayPath?.let { place(it, fileStore.trayFile(packId, revision)) }
                ?: trayImage?.let(trayIconMaker::encode)?.let { png ->
                    fileStore.trayFile(packId, revision).also { fileStore.writeAtomically(it, png); created += it }
                }

            withContext(NonCancellable) {
                transactions.run {
                    val old = packDao.get(packId)
                    if (old?.version != expectedVersion || (old == null && syncDao.isDeletedPack(packId))) {
                        throw LocalChangedException(packId)
                    }
                    val oldStickers = stickerDao.getForPack(packId)
                    val now = clock.now()
                    val keptIds = stickers.map { it.id }.toSet()
                    // The tray keeps following its sticker while it is the same file as before.
                    val oldTrayRemoteId = old?.trayIconPath?.let { syncDao.getFile(it)?.remoteId }
                    val newTrayRemoteId = pack.trayPath?.let { remoteFiles[it]?.id }
                    val trayStickerId = old?.trayStickerId?.takeIf {
                        it in keptIds && oldTrayRemoteId != null && oldTrayRemoteId == newTrayRemoteId
                    }
                    // A changed version makes WhatsApp reload the pack.
                    val version = (old?.version ?: 0) + 1
                    val entity = PackEntity(
                        id = packId,
                        name = pack.name,
                        author = pack.author,
                        isAnimated = pack.isAnimated,
                        trayIconPath = tray?.path,
                        version = version,
                        createdAt = old?.createdAt ?: now,
                        updatedAt = now,
                        trayStickerId = trayStickerId,
                        syncedVersion = version,
                        remoteVersion = remoteVersion,
                        // WhatsApp keeps knowing the pack by the identifier it was added with.
                        whatsappIdentifier = old?.whatsappIdentifier,
                    )
                    if (old == null) packDao.insert(entity) else packDao.update(entity)
                    removedStickerIds = oldStickers.map { it.id }.filter { it !in keptIds }
                    removedStickerIds.forEach { stickerDao.delete(it) }
                    stickers.forEach { sticker ->
                        val createdAt = oldStickers.firstOrNull { it.id == sticker.id }?.createdAt ?: now
                        stickerDao.upsert(sticker.toEntity(createdAt))
                    }
                    remembered.forEach { (file, remote) ->
                        syncDao.putFile(SyncFileEntity(file.path, file.length(), file.lastModified(), remote.sha256, remote.id))
                    }
                    stale = listOf(old?.trayIconPath) + oldStickers.filter { it.id in keptIds }.flatMap { it.paths() }
                }
                committed = true
            }
        } finally {
            if (!committed) created.forEach { it.delete() }
        }

        // Only now are the previous files unreferenced.
        val keptPaths = stickersPaths(packId) + listOfNotNull(packDao.get(packId)?.trayIconPath)
        removedStickerIds.forEach { fileStore.deleteSticker(packId, it) }
        stale.filterNotNull().filter { it !in keptPaths }.forEach { fileStore.deleteInPack(packId, it) }
        pack.stickers.forEach { sticker ->
            fileStore.layerFiles(packId, sticker.id).filter { it.path !in keptPaths }.forEach { it.delete() }
        }
    }

    override suspend fun deleteLocal(id: String, expectedVersion: Int) = withContext(io) {
        withContext(NonCancellable) {
            transactions.run {
                if (packDao.get(id)?.version != expectedVersion) throw LocalChangedException(id)
                packDao.delete(id)
                syncDao.deleteDeletedPack(id)
            }
        }
        fileStore.deletePack(id)
    }

    override suspend fun copyAsNewPack(id: String, name: String): String? = withContext(io) {
        val pack = packDao.get(id) ?: return@withContext null
        copyPack(pack, stickerDao.getForPack(id), name = name, whatsappIdentifier = null) { }
    }

    override suspend fun replaceWithCopy(id: String, expectedVersion: Int): String = withContext(io) {
        val pack = packDao.get(id)?.takeIf { it.version == expectedVersion } ?: throw LocalChangedException(id)
        val newId = copyPack(pack, stickerDao.getForPack(id), name = pack.name, whatsappIdentifier = pack.whatsappIdentifier ?: pack.id) {
            // Same transaction as the insert: either both packs are swapped or nothing changes.
            if (packDao.get(id)?.version != expectedVersion) throw LocalChangedException(id)
            packDao.delete(id)
            syncDao.deleteDeletedPack(id)
        }
        fileStore.deletePack(id)
        newId
    }

    /**
     * Inserts a copy of [pack] under new UUIDv7 ids, as a pack the server has never seen, and runs
     * [alsoInTransaction] in the same transaction. Returns the copy's id.
     */
    private suspend fun copyPack(
        pack: PackEntity,
        stickers: List<StickerEntity>,
        name: String,
        whatsappIdentifier: String?,
        alsoInTransaction: suspend () -> Unit,
    ): String {
        val newPackId = Ids.newId()
        var committed = false
        try {
            val copy = PackCopier(fileStore).copy(pack, stickers, newPackId)
            withContext(NonCancellable) {
                transactions.run {
                    val now = clock.now()
                    packDao.insert(
                        pack.copy(
                            id = newPackId,
                            name = name,
                            trayIconPath = copy.trayIconPath,
                            trayStickerId = copy.trayStickerId,
                            version = 1,
                            createdAt = now,
                            updatedAt = now,
                            syncedVersion = null,
                            remoteVersion = null,
                            whatsappIdentifier = whatsappIdentifier,
                        ),
                    )
                    copy.stickers.forEach { stickerDao.insert(it) }
                    alsoInTransaction()
                }
                committed = true
            }
        } finally {
            if (!committed) fileStore.deletePack(newPackId)
        }
        return newPackId
    }

    override suspend fun remoteFile(path: String): RemoteFile? = withContext(io) {
        val entry = syncDao.getFile(path) ?: return@withContext null
        val file = File(path)
        if (!file.isFile || file.length() != entry.size || file.lastModified() != entry.modifiedAt) {
            return@withContext null
        }
        RemoteFile(entry.remoteId, entry.sha256)
    }

    override suspend fun rememberRemoteFile(path: String, file: RemoteFile) = withContext(io) {
        val local = File(path)
        if (local.isFile) {
            syncDao.putFile(SyncFileEntity(path, local.length(), local.lastModified(), file.sha256, file.id))
        }
    }

    override suspend fun resetSyncState() = withContext(io) {
        withContext(NonCancellable) {
            transactions.run {
                syncDao.resetPacks()
                syncDao.clearFiles()
                syncDao.clearDeletedPacks()
            }
        }
    }

    private class Rendered(val webp: ByteArray, val image: Bitmap)

    private suspend fun render(source: StickerSource, maskPath: String?, layers: List<Layer>, item: BackupSticker): Rendered {
        val images = StickerBitmaps.loadLayerImages(layers)
        return when (source) {
            is StickerSource.Image -> {
                val bitmap = StickerBitmaps.decode(File(source.path)) ?: throw RestoreException("Unreadable source of sticker ${item.id}")
                val image = StickerBitmaps.render(renderer, bitmap, StickerBitmaps.loadMask(maskPath), layers, images, item.effect, item.autoFit)
                when (val fit = encoder.encode(image)) {
                    is FitResult.Success -> Rendered(fit.bytes, image)
                    is FitResult.TooLarge -> throw RestoreException("Sticker ${item.id} does not fit")
                }
            }
            is StickerSource.Animated -> when (val fit = animated.encode(source, layers, images, item.effect)) {
                is AnimatedFitResult.Success -> Rendered(fit.bytes, animated.renderFirstFrame(source, layers, images, item.effect))
                is AnimatedFitResult.TooLarge -> throw RestoreException("Sticker ${item.id} does not fit")
            }
        }
    }

    private suspend fun stickersPaths(packId: String): Set<String> =
        stickerDao.getForPack(packId).flatMap { it.paths() }.filterNotNull().toSet()

    /** Every file a sticker row points to. */
    private fun StickerEntity.paths(): List<String?> {
        val sticker = toModel()
        val sourcePath = when (val src = sticker.source) {
            is StickerSource.Image -> src.path
            is StickerSource.Animated -> src.path
        }
        return listOf(sourcePath, maskPath, renderedPath) +
            sticker.layers.filterIsInstance<Layer.Image>().flatMap { listOf(it.path, it.maskPath) }
    }

    private fun PackEntity.toSyncState() = PackSyncState(id, version, syncedVersion, remoteVersion)
}
