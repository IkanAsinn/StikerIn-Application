package com.ikanasinn.stikerin.core.data.repository

import android.graphics.Bitmap
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.FitResult
import com.ikanasinn.stikerin.core.webp.StaticStickerEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.inject.Inject

sealed interface AddStickerResult {
    data class Success(val sticker: Sticker) : AddStickerResult
    data object PackNotFound : AddStickerResult
    data object PackFull : AddStickerResult
    data object WrongPackType : AddStickerResult
    data class TooLarge(val smallestSize: Int, val limitBytes: Int) : AddStickerResult
}

interface StickerRepository {
    /** Saves [image] (already cropped, ideally 512x512) as a new static sticker. */
    suspend fun addStaticSticker(packId: String, image: Bitmap, emojis: List<String>): AddStickerResult
    suspend fun updateEmojis(stickerId: String, emojis: List<String>)
    suspend fun deleteSticker(stickerId: String)
    suspend fun reorder(packId: String, orderedIds: List<String>)
}

class OfflineStickerRepository @Inject constructor(
    private val packDao: PackDao,
    private val stickerDao: StickerDao,
    private val fileStore: FileStore,
    private val encoder: StaticStickerEncoder,
    private val trayIconMaker: TrayIconMaker,
    private val transactions: TransactionRunner,
    @IoDispatcher private val io: CoroutineDispatcher,
    private val clock: Clock,
) : StickerRepository {

    override suspend fun addStaticSticker(
        packId: String,
        image: Bitmap,
        emojis: List<String>,
    ): AddStickerResult = withContext(io) {
        // Cheap checks first, so a full or missing pack does not pay for encoding.
        precheck(packId)?.let { return@withContext it }

        // Slow work (encode, file writes) happens outside the transaction.
        val webp = when (val fit = encoder.encode(image)) {
            is FitResult.Success -> fit.bytes
            is FitResult.TooLarge -> return@withContext AddStickerResult.TooLarge(fit.smallestSize, fit.limitBytes)
        }
        val needsTray = packDao.get(packId)?.trayIconPath == null
        val trayPng = if (needsTray) trayIconMaker.encode(image) else null

        val id = UUID.randomUUID().toString()
        val sourceFile = fileStore.stickerSourceFile(packId, id)
        val webpFile = fileStore.stickerWebpFile(packId, id)
        // Set inside the non-cancellable block, so it is reliable even if the caller is
        // cancelled while the transaction commits.
        var result: AddStickerResult? = null
        try {
            fileStore.writeAtomically(sourceFile, image.toPng())
            fileStore.writeAtomically(webpFile, webp)

            atomically(onCommitted = { result = it }) {
                // Re-check inside the transaction: the pack may have changed while encoding.
                precheck(packId)?.let { return@atomically it }
                val now = clock.now()
                val sticker = Sticker(
                    id = id,
                    packId = packId,
                    order = stickerDao.maxOrder(packId) + 1,
                    source = StickerSource.Image(sourceFile.path),
                    maskPath = null,
                    keepBackground = true,
                    layers = emptyList(),
                    emojis = emojis,
                    effect = null,
                    renderedPath = webpFile.path,
                )
                stickerDao.insert(sticker.toEntity(createdAt = now))
                if (trayPng != null && packDao.get(packId)?.trayIconPath == null) {
                    // First sticker becomes the default tray icon.
                    val tray = fileStore.trayFile(packId)
                    fileStore.writeAtomically(tray, trayPng)
                    packDao.setTrayIconIfMissing(packId, tray.path)
                }
                packDao.bumpVersion(packId, now)
                AddStickerResult.Success(sticker)
            }
        } finally {
            // Leave no orphan files when the sticker was not stored (rejected or exception).
            if (result !is AddStickerResult.Success) fileStore.deleteSticker(packId, id)
        }
    }

    /**
     * Runs [block] in a transaction, then [onCommitted] with its result, both non-cancellable.
     * A caller cancelled mid-commit still gets CancellationException afterwards, but the work
     * that depends on the commit (recording the result, deleting files) has already happened,
     * so cleanup never mistakes committed work for failed work.
     */
    private suspend fun <T> atomically(
        onCommitted: (T) -> Unit = {},
        block: suspend () -> T,
    ): T = withContext(NonCancellable) { transactions.run(block).also(onCommitted) }

    private suspend fun precheck(packId: String): AddStickerResult? {
        val pack = packDao.get(packId) ?: return AddStickerResult.PackNotFound
        if (pack.isAnimated) return AddStickerResult.WrongPackType
        if (stickerDao.count(packId) >= MAX_STICKERS) return AddStickerResult.PackFull
        return null
    }

    override suspend fun updateEmojis(stickerId: String, emojis: List<String>) = withContext(io) {
        atomically {
            val sticker = stickerDao.get(stickerId) ?: return@atomically
            stickerDao.updateEmojis(stickerId, encodeEmojis(emojis))
            packDao.bumpVersion(sticker.packId, clock.now())
        }
    }

    override suspend fun deleteSticker(stickerId: String) = withContext(io) {
        // Files go only after the rows are committed, so the provider never lists a missing file.
        atomically(onCommitted = { packId -> packId?.let { fileStore.deleteSticker(it, stickerId) } }) {
            val sticker = stickerDao.get(stickerId) ?: return@atomically null
            stickerDao.delete(stickerId)
            // Keep order dense.
            stickerDao.reorder(stickerDao.getForPack(sticker.packId).map { it.id })
            packDao.bumpVersion(sticker.packId, clock.now())
            sticker.packId
        }
        Unit
    }

    override suspend fun reorder(packId: String, orderedIds: List<String>) = withContext(io) {
        atomically {
            val existing = stickerDao.getForPack(packId).map { it.id }.toSet()
            require(orderedIds.toSet() == existing && orderedIds.size == existing.size) {
                "orderedIds must contain exactly the pack's stickers"
            }
            stickerDao.reorder(orderedIds)
            packDao.bumpVersion(packId, clock.now())
        }
    }

    private fun Bitmap.toPng(): ByteArray {
        val out = ByteArrayOutputStream()
        check(compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG compression failed" }
        return out.toByteArray()
    }

    companion object {
        const val MAX_STICKERS = 30
    }
}
