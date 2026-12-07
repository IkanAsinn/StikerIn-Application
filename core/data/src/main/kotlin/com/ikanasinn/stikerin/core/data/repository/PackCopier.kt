package com.ikanasinn.stikerin.core.data.repository

import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.StickerSource
import java.io.File

/** A pack's files copied under new ids, ready to be inserted (see [PackCopier]). */
internal class PackCopy(
    val packId: String,
    val trayIconPath: String?,
    val trayStickerId: String?,
    val stickers: List<StickerEntity>,
)

/** Copies a pack's files under fresh UUIDv7 ids for the pack, its stickers and their layers. */
internal class PackCopier(private val fileStore: FileStore) {
    /**
     * Copies the files only; the caller inserts the rows. If the copy (or the caller's insert)
     * fails, the caller removes the copied files with [FileStore.deletePack] on [PackCopy.packId].
     */
    fun copy(pack: PackEntity, stickers: List<StickerEntity>, newPackId: String = Ids.newId()): PackCopy {
        val newIds = stickers.associate { it.id to Ids.newId() }
        fun copy(path: String?, target: File): String? {
            val source = path?.let(::File)?.takeIf { it.isFile } ?: return null
            fileStore.copyAtomically(source, target)
            return target.path
        }
        val copies = stickers.map { entity ->
            val sticker = entity.toModel()
            val newId = newIds.getValue(sticker.id)
            val source = when (val src = sticker.source) {
                is StickerSource.Image ->
                    src.copy(path = checkNotNull(copy(src.path, fileStore.stickerSourceFile(newPackId, newId))))
                is StickerSource.Gif ->
                    src.copy(path = checkNotNull(copy(src.path, fileStore.animatedSourceFile(newPackId, newId, isGif = true))))
                is StickerSource.Video ->
                    src.copy(path = checkNotNull(copy(src.path, fileStore.animatedSourceFile(newPackId, newId, isGif = false))))
            }
            val revision = fileStore.newRevision()
            val layers = sticker.layers.map { layer ->
                val newLayerId = Ids.newId()
                when (layer) {
                    is Layer.Text -> layer.copy(id = newLayerId)
                    is Layer.Image -> layer.copy(
                        id = newLayerId,
                        path = copy(layer.path, fileStore.layerImageFile(newPackId, newId, newLayerId)) ?: layer.path,
                        maskPath = copy(layer.maskPath, fileStore.layerMaskFile(newPackId, newId, newLayerId, revision)),
                    )
                }
            }
            sticker.copy(
                id = newId,
                packId = newPackId,
                source = source,
                maskPath = copy(sticker.maskPath, fileStore.stickerMaskFile(newPackId, newId, revision)),
                layers = layers,
                renderedPath = copy(sticker.renderedPath, fileStore.stickerWebpFile(newPackId, newId, revision)),
            ).toEntity(entity.createdAt)
        }
        return PackCopy(
            packId = newPackId,
            trayIconPath = copy(pack.trayIconPath, fileStore.trayFile(newPackId, fileStore.newRevision())),
            trayStickerId = pack.trayStickerId?.let(newIds::get),
            stickers = copies,
        )
    }
}
