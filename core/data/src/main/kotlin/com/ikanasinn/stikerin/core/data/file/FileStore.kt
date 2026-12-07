package com.ikanasinn.stikerin.core.data.file

import com.ikanasinn.stikerin.core.model.Ids
import java.io.File

/**
 * Owns the on-disk layout: `filesDir/packs/<packId>/`.
 * - `src_<stickerId>.png`: editable source of a static sticker (cropped 512x512, lossless)
 * - `anim_<stickerId>.gif|.video`: original GIF or video of an animated sticker
 * - `mask_<stickerId>[_<rev>].png`: background-removal mask (alpha channel), absent = keep background
 * - `<stickerId>[_<rev>].webp`: last render, served to WhatsApp
 * - `tray[_<rev>].png`: 96x96 tray icon
 * - `img_<stickerId>_<layerId>.png`: source of an image layer (never changes for a layer id)
 * - `imgmask_<stickerId>_<layerId>_<rev>.png`: mask of an image layer
 *
 * Files that are replaced after creation get a new revision suffix instead of being
 * overwritten: the new file is written, the DB is pointed at it, and only then is the old
 * file deleted. A failed commit therefore never leaves the DB pointing at mismatched files.
 */
class FileStore(private val rootDir: File) {
    fun packDir(packId: String): File = File(rootDir, packId.requireSafe())

    fun stickerSourceFile(packId: String, stickerId: String): File =
        File(packDir(packId), "src_${stickerId.requireSafe()}.png")

    /** The original file of an animated sticker; [isGif] picks `.gif`, otherwise `.video`. */
    fun animatedSourceFile(packId: String, stickerId: String, isGif: Boolean): File =
        File(packDir(packId), "anim_${stickerId.requireSafe()}.${if (isGif) "gif" else "video"}")

    fun stickerMaskFile(packId: String, stickerId: String, revision: String? = null): File =
        File(packDir(packId), "mask_${stickerId.requireSafe()}${revision.suffix()}.png")

    fun stickerWebpFile(packId: String, stickerId: String, revision: String? = null): File =
        File(packDir(packId), "${stickerId.requireSafe()}${revision.suffix()}.webp")

    fun layerImageFile(packId: String, stickerId: String, layerId: String): File =
        File(packDir(packId), "img_${stickerId.requireSafe()}_${layerId.requireSafe()}.png")

    fun layerMaskFile(packId: String, stickerId: String, layerId: String, revision: String): File =
        File(packDir(packId), "imgmask_${stickerId.requireSafe()}_${layerId.requireSafe()}${revision.suffix()}.png")

    /** Every image-layer file of a sticker, referenced or not. */
    fun layerFiles(packId: String, stickerId: String): List<File> {
        val id = stickerId.requireSafe()
        return packDir(packId).listFiles()?.filter { file ->
            file.name.endsWith(".png") && (file.name.startsWith("img_${id}_") || file.name.startsWith("imgmask_${id}_"))
        }.orEmpty()
    }

    fun trayFile(packId: String, revision: String? = null): File =
        File(packDir(packId), "tray${revision.suffix()}.png")

    /** A fresh suffix for a replacement file. */
    fun newRevision(): String = Ids.newShortKey()

    /** Deletes [path] if it is a file inside [packId]'s directory; null or foreign paths are ignored. */
    fun deleteInPack(packId: String, path: String?) {
        if (path == null) return
        val file = File(path)
        if (file.parentFile?.canonicalFile == packDir(packId).canonicalFile) file.delete()
        deleteDirIfEmpty(packId)
    }

    /** Writes via a temp file + rename so a reader never sees a half-written file. */
    fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "Cannot write ${target.name}" }
        }
    }

    /** Copies [source] to [target] via a temp file + rename, without loading it into memory. */
    fun copyAtomically(source: File, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        source.inputStream().use { input -> tmp.outputStream().use { output -> input.copyTo(output) } }
        if (!tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "Cannot write ${target.name}" }
        }
    }

    fun deletePack(packId: String) {
        packDir(packId).deleteRecursively()
    }

    /** Names of the pack directories on disk (each one is a pack id). */
    fun packDirNames(): List<String> =
        rootDir.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()

    fun deleteSticker(packId: String, stickerId: String) {
        stickerSourceFile(packId, stickerId).delete()
        animatedSourceFile(packId, stickerId, isGif = true).delete()
        animatedSourceFile(packId, stickerId, isGif = false).delete()
        val id = stickerId.requireSafe()
        packDir(packId).listFiles()?.forEach { file ->
            val name = file.name
            val isMask = name == "mask_$id.png" || (name.startsWith("mask_${id}_") && name.endsWith(".png"))
            val isWebp = name == "$id.webp" || (name.startsWith("${id}_") && name.endsWith(".webp"))
            if (isMask || isWebp) file.delete()
        }
        layerFiles(packId, stickerId).forEach { it.delete() }
        deleteDirIfEmpty(packId)
    }

    /**
     * A write racing a pack deletion recreates the directory; once its files are cleaned up
     * the empty directory would stay forever. Writes create it again whenever needed.
     */
    private fun deleteDirIfEmpty(packId: String) {
        val dir = packDir(packId)
        if (dir.list()?.isEmpty() == true) dir.delete()
    }

    private fun String?.suffix(): String = if (this == null) "" else "_${requireSafe()}"

    private fun String.requireSafe(): String {
        require(isNotEmpty() && all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            "Unsafe id: $this"
        }
        return this
    }

    companion object {
        const val TRAY_FILE_NAME = "tray.png"

        /** True for `tray.png` and its revisions. */
        fun isTrayFileName(name: String): Boolean =
            name == TRAY_FILE_NAME || (name.startsWith("tray_") && name.endsWith(".png"))
    }
}
