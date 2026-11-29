package com.ikanasinn.stikerin.core.data.file

import java.io.File

/**
 * Owns the on-disk layout: `filesDir/packs/<packId>/`.
 * - `src_<stickerId>.png`: editable source (cropped 512x512, lossless)
 * - `mask_<stickerId>.png`: background-removal mask (alpha channel), absent = keep background
 * - `<stickerId>.webp`: last render, served to WhatsApp
 * - `tray.png`: 96x96 tray icon
 */
class FileStore(private val rootDir: File) {
    fun packDir(packId: String): File = File(rootDir, packId.requireSafe())

    fun stickerSourceFile(packId: String, stickerId: String): File =
        File(packDir(packId), "src_${stickerId.requireSafe()}.png")

    fun stickerMaskFile(packId: String, stickerId: String): File =
        File(packDir(packId), "mask_${stickerId.requireSafe()}.png")

    fun stickerWebpFile(packId: String, stickerId: String): File =
        File(packDir(packId), "${stickerId.requireSafe()}.webp")

    fun trayFile(packId: String): File = File(packDir(packId), TRAY_FILE_NAME)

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

    fun deletePack(packId: String) {
        packDir(packId).deleteRecursively()
    }

    fun deleteSticker(packId: String, stickerId: String) {
        stickerSourceFile(packId, stickerId).delete()
        stickerMaskFile(packId, stickerId).delete()
        stickerWebpFile(packId, stickerId).delete()
    }

    private fun String.requireSafe(): String {
        require(isNotEmpty() && all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            "Unsafe id: $this"
        }
        return this
    }

    companion object {
        const val TRAY_FILE_NAME = "tray.png"
    }
}
