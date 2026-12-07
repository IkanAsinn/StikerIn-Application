package com.ikanasinn.stikerin.core.data.repository

import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity
import com.ikanasinn.stikerin.core.model.Ids
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Gives packs, stickers and layers made before every id became a UUIDv7 new UUIDv7 ids (the
 * backup server only accepts UUIDv7). Each such pack is copied under new ids and the old one
 * removed; it keeps its old id as its WhatsApp identifier, so WhatsApp still finds it.
 * Runs at startup and does nothing once every id is a UUIDv7.
 */
class LegacyIdMigration @Inject constructor(
    private val packDao: PackDao,
    private val stickerDao: StickerDao,
    private val fileStore: FileStore,
    private val transactions: TransactionRunner,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    /** Returns how many packs got new ids. */
    suspend fun run(): Int = withContext(io) {
        var migrated = 0
        for (pack in packDao.getAll()) {
            val stickers = stickerDao.getForPack(pack.id)
            if (!needsNewIds(pack, stickers)) continue
            migrate(pack, stickers)
            migrated++
        }
        migrated
    }

    private suspend fun migrate(pack: PackEntity, stickers: List<StickerEntity>) {
        val newPackId = Ids.newId()
        var committed = false
        try {
            val copy = PackCopier(fileStore).copy(pack, stickers, newPackId)
            withContext(NonCancellable) {
                transactions.run {
                    packDao.insert(
                        pack.copy(
                            id = newPackId,
                            trayIconPath = copy.trayIconPath,
                            trayStickerId = copy.trayStickerId,
                            // The sticker file names changed: WhatsApp must load the pack again.
                            version = pack.version + 1,
                            // Ids that are not UUIDv7 never reached the server.
                            syncedVersion = null,
                            remoteVersion = null,
                            whatsappIdentifier = pack.whatsappIdentifier ?: pack.id,
                        ),
                    )
                    copy.stickers.forEach { stickerDao.insert(it) }
                    packDao.delete(pack.id)
                }
                committed = true
            }
        } finally {
            if (!committed) fileStore.deletePack(newPackId)
        }
        fileStore.deletePack(pack.id)
    }

    private fun needsNewIds(pack: PackEntity, stickers: List<StickerEntity>): Boolean =
        !Ids.isUuidV7(pack.id) || stickers.any { entity ->
            !Ids.isUuidV7(entity.id) || entity.toModel().layers.any { !Ids.isUuidV7(it.id) }
        }
}
