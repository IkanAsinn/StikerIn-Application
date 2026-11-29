package com.ikanasinn.stikerin.core.data.repository

import android.graphics.Bitmap
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.effects.QualityEffects
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.MaskBitmaps
import com.ikanasinn.stikerin.core.webp.FitResult
import com.ikanasinn.stikerin.core.webp.StaticStickerEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.inject.Inject

sealed interface AddStickerResult {
    data class Success(val sticker: Sticker) : AddStickerResult
    data object PackNotFound : AddStickerResult
    data object PackFull : AddStickerResult
    data object WrongPackType : AddStickerResult
    data class TooLarge(val smallestSize: Int, val limitBytes: Int) : AddStickerResult
}

/** What the editor needs to edit a sticker non-destructively. */
class EditableSticker(
    /** Image layers whose file is missing are already left out of [Sticker.layers]. */
    val sticker: Sticker,
    /** The cropped 512x512 source, never modified by edits. */
    val source: Bitmap,
    /** The saved mask, or null when the sticker has none (background kept). */
    val mask: AlphaMask?,
    /** Pixels of the image layers, by layer id. */
    val images: Map<String, LayerImage> = emptyMap(),
)

/**
 * Everything the editor saves. [keepBackground] records the "Hapus otomatis" toggle (true = off).
 * Image layers take their pixels from [images] (by layer id); their `path`/`maskPath` are
 * assigned by the repository, and an image layer without an entry in [images] is dropped.
 */
class StickerEdit(
    val mask: AlphaMask?,
    val keepBackground: Boolean,
    val layers: List<Layer> = emptyList(),
    val images: Map<String, LayerImage> = emptyMap(),
    val effect: QualityEffect? = null,
)

sealed interface UpdateStickerResult {
    data class Success(val sticker: Sticker) : UpdateStickerResult
    data object NotFound : UpdateStickerResult
    data class TooLarge(val smallestSize: Int, val limitBytes: Int) : UpdateStickerResult
}

interface StickerRepository {
    /** Saves [image] (already cropped, ideally 512x512) as a new static sticker. */
    suspend fun addStaticSticker(packId: String, image: Bitmap, emojis: List<String>): AddStickerResult
    suspend fun updateEmojis(stickerId: String, emojis: List<String>)
    suspend fun deleteSticker(stickerId: String)
    suspend fun reorder(packId: String, orderedIds: List<String>)

    /** Loads the source and mask of a sticker for editing; null if it no longer exists. */
    suspend fun getEditable(stickerId: String): EditableSticker?

    /**
     * Saves the mask, layers and effect, and re-renders the WebP. [StickerEdit.mask] null removes
     * the mask file. Bumps the pack version, and refreshes the tray icon when it was made from
     * this sticker.
     */
    suspend fun updateSticker(stickerId: String, edit: StickerEdit): UpdateStickerResult
}

class OfflineStickerRepository @Inject constructor(
    private val packDao: PackDao,
    private val stickerDao: StickerDao,
    private val fileStore: FileStore,
    private val encoder: StaticStickerEncoder,
    private val trayIconMaker: TrayIconMaker,
    private val renderer: StickerRenderer,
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
                    packDao.setTrayIconIfMissing(packId, tray.path, id)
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

    override suspend fun getEditable(stickerId: String): EditableSticker? = withContext(io) {
        val entity = stickerDao.get(stickerId) ?: return@withContext null
        val source = StickerBitmaps.loadSource(fileStore, entity.packId, entity.id) ?: return@withContext null
        val sticker = entity.toModel()
        val images = StickerBitmaps.loadLayerImages(sticker.layers)
        EditableSticker(
            sticker = sticker.copy(layers = sticker.layers.filter { it !is Layer.Image || it.id in images }),
            source = source,
            mask = StickerBitmaps.loadMask(entity.maskPath),
            images = images,
        )
    }

    override suspend fun updateSticker(stickerId: String, edit: StickerEdit): UpdateStickerResult = withContext(io) {
        val entity = stickerDao.get(stickerId) ?: return@withContext UpdateStickerResult.NotFound
        val packId = entity.packId
        val source = StickerBitmaps.loadSource(fileStore, packId, stickerId)
            ?: return@withContext UpdateStickerResult.NotFound
        val layers = edit.layers.filter { it !is Layer.Image || it.id in edit.images }
        val effect = edit.effect?.takeUnless(QualityEffects::isIdentity)
        val image = StickerBitmaps.render(renderer, source, edit.mask, layers, edit.images, effect)

        // Encode everything first: a sticker that cannot fit leaves the saved state untouched.
        val webp = when (val fit = encoder.encode(image)) {
            is FitResult.Success -> fit.bytes
            is FitResult.TooLarge -> return@withContext UpdateStickerResult.TooLarge(fit.smallestSize, fit.limitBytes)
        }
        val trayPng = if (packDao.get(packId)?.trayStickerId == stickerId) trayIconMaker.encode(image) else null
        val maskPng = edit.mask?.let(MaskBitmaps::encodePng)

        // New files get new names: the old ones stay valid until the DB points elsewhere.
        val revision = fileStore.newRevision()
        val webpFile = fileStore.stickerWebpFile(packId, stickerId, revision)
        val maskFile = maskPng?.let { fileStore.stickerMaskFile(packId, stickerId, revision) }
        val trayFile = trayPng?.let { fileStore.trayFile(packId, revision) }
        val layerFiles = layers.filterIsInstance<Layer.Image>().map { layer ->
            val pixels = edit.images.getValue(layer.id)
            val src = fileStore.layerImageFile(packId, stickerId, layer.id)
            val mask = pixels.mask?.takeUnless { it.isFullyOpaque }
            LayerFiles(
                layerId = layer.id,
                source = src,
                // A layer's source never changes, so an existing file is kept as it is.
                sourcePng = if (src.isFile) null else pixels.bitmap.toPng(),
                mask = mask?.let { fileStore.layerMaskFile(packId, stickerId, layer.id, revision) },
                maskPng = mask?.let(MaskBitmaps::encodePng),
            )
        }
        val savedLayers = layers.map { layer ->
            if (layer !is Layer.Image) return@map layer
            val files = layerFiles.first { it.layerId == layer.id }
            layer.copy(path = files.source.path, maskPath = files.mask?.path)
        }
        val newFiles = listOfNotNull(webpFile, maskFile, trayFile) +
            layerFiles.flatMap { listOfNotNull(it.source.takeIf { _ -> it.sourcePng != null }, it.mask) }
        val keptPaths = (listOfNotNull(webpFile, maskFile) + layerFiles.flatMap { listOfNotNull(it.source, it.mask) })
            .map { it.path }
            .toSet()

        var result: UpdateStickerResult? = null
        // Files that are unreferenced once the transaction commits.
        var unreferenced: List<String?> = emptyList()
        try {
            withContext(NonCancellable) {
                maskFile?.let { fileStore.writeAtomically(it, maskPng) }
                layerFiles.forEach { files ->
                    files.sourcePng?.let { fileStore.writeAtomically(files.source, it) }
                    files.mask?.let { fileStore.writeAtomically(it, checkNotNull(files.maskPng)) }
                }
                fileStore.writeAtomically(webpFile, webp)
                trayFile?.let { fileStore.writeAtomically(it, trayPng) }
            }
            atomically(onCommitted = { result = it }) {
                // Re-read inside the transaction: the sticker may have been deleted meanwhile.
                val current = stickerDao.get(stickerId) ?: return@atomically UpdateStickerResult.NotFound
                stickerDao.updateContent(
                    id = stickerId,
                    maskPath = maskFile?.path,
                    keepBackground = edit.keepBackground,
                    layersJson = StikerinJson.encodeToString<List<Layer>>(savedLayers),
                    effectJson = effect?.let { StikerinJson.encodeToString(it) },
                    renderedPath = webpFile.path,
                )
                val oldTray = packDao.get(packId)?.trayIconPath
                val trayUpdated = trayFile != null && packDao.updateTrayPath(packId, trayFile.path, stickerId) > 0
                packDao.bumpVersion(packId, clock.now())
                val staleTray = if (trayUpdated) oldTray?.takeIf { it != trayFile?.path } else trayFile?.path
                // Old renders and masks, plus image-layer files of removed layers or old revisions.
                unreferenced = (
                    listOf(current.maskPath, current.renderedPath) +
                        fileStore.layerFiles(packId, stickerId).map { it.path }
                    ).filter { it != null && it !in keptPaths } + staleTray
                UpdateStickerResult.Success(
                    current.toModel().copy(
                        maskPath = maskFile?.path,
                        keepBackground = edit.keepBackground,
                        layers = savedLayers,
                        effect = effect,
                        renderedPath = webpFile.path,
                    ),
                )
            }
        } finally {
            if (result is UpdateStickerResult.Success) {
                unreferenced.forEach { fileStore.deleteInPack(packId, it) }
            } else {
                // Not stored (sticker gone or exception): drop the files written above.
                newFiles.forEach { it.delete() }
            }
        }
        checkNotNull(result)
    }

    private class LayerFiles(
        val layerId: String,
        val source: File,
        /** Null when [source] already exists. */
        val sourcePng: ByteArray?,
        val mask: File?,
        val maskPng: ByteArray?,
    )

    private fun Bitmap.toPng(): ByteArray {
        val out = ByteArrayOutputStream()
        check(compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG compression failed" }
        return out.toByteArray()
    }

    companion object {
        const val MAX_STICKERS = 30
    }
}
