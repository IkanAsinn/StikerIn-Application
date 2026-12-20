package com.ikanasinn.stikerin.core.data.repository

import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.AnimatedStickerRenderer
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.dao.SyncDao
import com.ikanasinn.stikerin.core.database.entity.DeletedPackEntity
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.model.StickerPack
import com.ikanasinn.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject

interface PackRepository {
    fun observePacks(): Flow<List<PackWithStickers>>
    fun observePack(id: String): Flow<PackWithStickers?>
    /** [isAnimated] is fixed for the pack's life: WhatsApp packs cannot mix static and animated. */
    suspend fun createPack(name: String, author: String, isAnimated: Boolean = false): StickerPack
    suspend fun updatePackInfo(id: String, name: String, author: String)
    suspend fun deletePack(id: String)

    /** Renders the tray icon from a sticker's source. Returns false if it failed. */
    suspend fun setTrayIconFromSticker(packId: String, stickerId: String): Boolean

    /** Blocking reads for the WhatsApp ContentProvider (never call on the main thread). */
    fun getPacksBlocking(): List<PackWithStickers>

    /** The pack WhatsApp knows as [identifier] (see [com.ikanasinn.stikerin.core.model.StickerPack.whatsAppId]). */
    fun getPackByWhatsAppIdBlocking(identifier: String): PackWithStickers?
}

class OfflinePackRepository @Inject constructor(
    private val packDao: PackDao,
    private val stickerDao: StickerDao,
    private val syncDao: SyncDao,
    private val fileStore: FileStore,
    private val trayIconMaker: TrayIconMaker,
    private val renderer: StickerRenderer,
    private val animated: AnimatedStickerRenderer,
    private val transactions: TransactionRunner,
    @IoDispatcher private val io: CoroutineDispatcher,
    private val clock: Clock,
) : PackRepository {

    override fun observePacks(): Flow<List<PackWithStickers>> =
        packDao.observeAll().map { list -> list.map { it.toModel() } }

    override fun observePack(id: String): Flow<PackWithStickers?> =
        packDao.observe(id).map { it?.toModel() }

    override suspend fun createPack(name: String, author: String, isAnimated: Boolean): StickerPack = withContext(io) {
        val now = clock.now()
        val entity = PackEntity(
            id = Ids.newId(),
            name = name.trim(),
            author = author.trim(),
            isAnimated = isAnimated,
            trayIconPath = null,
            version = 1,
            createdAt = now,
            updatedAt = now,
        )
        packDao.insert(entity)
        fileStore.packDir(entity.id).mkdirs()
        entity.toModel()
    }

    override suspend fun updatePackInfo(id: String, name: String, author: String) = withContext(io) {
        packDao.updateInfo(id, name.trim(), author.trim(), clock.now())
    }

    override suspend fun deletePack(id: String) = withContext(io) {
        withContext(NonCancellable) {
            transactions.run {
                // A pack on the backup server is deleted there by the next sync.
                if (packDao.get(id)?.remoteVersion != null) syncDao.insertDeletedPack(DeletedPackEntity(id))
                packDao.delete(id)
            }
        }
        fileStore.deletePack(id)
    }

    override suspend fun setTrayIconFromSticker(packId: String, stickerId: String): Boolean =
        withContext(io) {
            if (packDao.get(packId) == null) return@withContext false
            val sticker = stickerDao.get(stickerId)?.takeIf { it.packId == packId }
                ?: return@withContext false
            // The tray shows the sticker as rendered: mask, layers and effect included.
            val model = sticker.toModel()
            val images = StickerBitmaps.loadLayerImages(model.layers)
            val image = when (val src = model.source) {
                is StickerSource.Animated ->
                    runCatching { animated.renderFirstFrame(src, model.layers, images, model.effect) }.getOrNull()
                is StickerSource.Image -> StickerBitmaps.loadSource(fileStore, packId, sticker.id)?.let { source ->
                    StickerBitmaps.render(renderer, source, StickerBitmaps.loadMask(model.maskPath), model.layers, images, model.effect, model.autoFit)
                }
            } ?: return@withContext false
            val png = trayIconMaker.encode(image) ?: return@withContext false
            // A new file name, so the current tray stays valid until the row points elsewhere.
            val tray = fileStore.trayFile(packId, fileStore.newRevision())
            var updated = false
            var oldTray: String? = null
            try {
                withContext(NonCancellable) {
                    fileStore.writeAtomically(tray, png)
                    transactions.run {
                        oldTray = packDao.get(packId)?.trayIconPath
                        // Partial update: the decode/encode above is slow, so never write back a stale row.
                        updated = packDao.setTrayIcon(packId, tray.path, sticker.id, clock.now()) > 0
                    }
                }
            } finally {
                // Only after the commit is the previous tray unreferenced.
                if (updated) fileStore.deleteInPack(packId, oldTray) else tray.delete()
            }
            updated
        }

    override fun getPacksBlocking(): List<PackWithStickers> =
        packDao.getAllBlocking().map { pack ->
            PackWithStickers(pack.toModel(), stickerDao.getForPackBlocking(pack.id).map { it.toModel() })
        }

    override fun getPackByWhatsAppIdBlocking(identifier: String): PackWithStickers? =
        packDao.getByWhatsAppIdBlocking(identifier)?.let { pack ->
            PackWithStickers(pack.toModel(), stickerDao.getForPackBlocking(pack.id).map { it.toModel() })
        }
}
