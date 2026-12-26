package com.ikanasinn.stikerin.core.data.sync

import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.StickerSource

/**
 * A pack as the backup sync sees it: its content plus the files it is made of. Rendered WebP
 * files are not part of it: they are made again from the sources on the phone that restores.
 *
 * File paths ([StickerSource.path], [BackupSticker.maskPath], [Layer.Image.path] and
 * [Layer.Image.maskPath], [trayPath]) point to local files: the pack's own files when read from
 * this phone, downloaded files when coming from the server.
 */
data class BackupPack(
    val id: String,
    val name: String,
    val author: String,
    val isAnimated: Boolean,
    val trayPath: String?,
    val stickers: List<BackupSticker>,
)

data class BackupSticker(
    val id: String,
    val emojis: List<String>,
    val keepBackground: Boolean,
    val source: StickerSource,
    val maskPath: String?,
    val layers: List<Layer>,
    val effect: QualityEffect?,
    /** See [com.ikanasinn.stikerin.core.model.Sticker.autoFit]. Backups from before it existed read as true. */
    val autoFit: Boolean = true,
)

/** A local pack and where it stands with the server. */
data class PackSyncState(
    val id: String,
    /** Bumped on every change on this phone. */
    val version: Int,
    /** [version] at the last successful sync; null = never synced. */
    val syncedVersion: Int?,
    /** The server's version; null = not on the server yet. */
    val remoteVersion: Int?,
) {
    /** True when the pack changed on this phone since the last sync (or was never synced). */
    val hasLocalChanges: Boolean get() = syncedVersion != version
}

/** A local pack read for upload, with the [version] it was read at. */
data class LocalBackupPack(val pack: BackupPack, val state: PackSyncState)

/** An uploaded file, remembered so an unchanged file is not hashed or uploaded again. */
data class RemoteFile(val id: String, val sha256: String)
