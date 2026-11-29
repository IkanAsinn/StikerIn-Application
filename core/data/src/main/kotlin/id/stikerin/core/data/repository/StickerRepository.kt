package id.stikerin.core.data.repository

import android.graphics.Bitmap
import id.stikerin.core.data.di.IoDispatcher
import id.stikerin.core.data.file.FileStore
import id.stikerin.core.database.dao.PackDao
import id.stikerin.core.database.dao.StickerDao
import id.stikerin.core.model.Sticker
import id.stikerin.core.model.StickerSource
import id.stikerin.core.webp.FitResult
import id.stikerin.core.webp.StaticStickerEncoder
import id.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CoroutineDispatcher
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
    @IoDispatcher private val io: CoroutineDispatcher,
    private val clock: Clock,
) : StickerRepository {

    override suspend fun addStaticSticker(
        packId: String,
        image: Bitmap,
        emojis: List<String>,
    ): AddStickerResult = withContext(io) {
        val pack = packDao.get(packId) ?: return@withContext AddStickerResult.PackNotFound
        if (pack.isAnimated) return@withContext AddStickerResult.WrongPackType
        if (stickerDao.count(packId) >= MAX_STICKERS) return@withContext AddStickerResult.PackFull

        val webp = when (val fit = encoder.encode(image)) {
            is FitResult.Success -> fit.bytes
            is FitResult.TooLarge -> return@withContext AddStickerResult.TooLarge(fit.smallestSize, fit.limitBytes)
        }

        val id = UUID.randomUUID().toString()
        val sourceFile = fileStore.stickerSourceFile(packId, id)
        val webpFile = fileStore.stickerWebpFile(packId, id)
        fileStore.writeAtomically(sourceFile, image.toPng())
        fileStore.writeAtomically(webpFile, webp)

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
        val now = clock.now()
        stickerDao.insert(sticker.toEntity(createdAt = now))

        var updated = pack.copy(version = pack.version + 1, updatedAt = now)
        if (pack.trayIconPath == null) {
            // First sticker becomes the default tray icon.
            trayIconMaker.encode(image)?.let { png ->
                val tray = fileStore.trayFile(packId)
                fileStore.writeAtomically(tray, png)
                updated = updated.copy(trayIconPath = tray.path)
            }
        }
        packDao.update(updated)
        AddStickerResult.Success(sticker)
    }

    override suspend fun updateEmojis(stickerId: String, emojis: List<String>) = withContext(io) {
        val sticker = stickerDao.get(stickerId) ?: return@withContext
        stickerDao.updateEmojis(stickerId, encodeEmojis(emojis))
        packDao.bumpVersion(sticker.packId, clock.now())
    }

    override suspend fun deleteSticker(stickerId: String) = withContext(io) {
        val sticker = stickerDao.get(stickerId) ?: return@withContext
        stickerDao.delete(stickerId)
        fileStore.deleteSticker(sticker.packId, stickerId)
        // Keep order dense.
        stickerDao.reorder(stickerDao.getForPack(sticker.packId).map { it.id })
        packDao.bumpVersion(sticker.packId, clock.now())
    }

    override suspend fun reorder(packId: String, orderedIds: List<String>) = withContext(io) {
        val existing = stickerDao.getForPack(packId).map { it.id }.toSet()
        require(orderedIds.toSet() == existing && orderedIds.size == existing.size) {
            "orderedIds must contain exactly the pack's stickers"
        }
        stickerDao.reorder(orderedIds)
        packDao.bumpVersion(packId, clock.now())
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
