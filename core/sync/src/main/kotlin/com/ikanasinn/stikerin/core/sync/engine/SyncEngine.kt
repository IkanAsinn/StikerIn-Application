package com.ikanasinn.stikerin.core.sync.engine

import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.LocalChangedException
import com.ikanasinn.stikerin.core.data.sync.PackSyncState
import com.ikanasinn.stikerin.core.data.sync.PackSyncStore
import com.ikanasinn.stikerin.core.data.sync.RemoteFile
import com.ikanasinn.stikerin.core.data.sync.RestoreException
import com.ikanasinn.stikerin.core.fonts.FontIds
import com.ikanasinn.stikerin.core.fonts.FontRepository
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.sync.api.ApiException
import com.ikanasinn.stikerin.core.sync.api.FileKinds
import com.ikanasinn.stikerin.core.sync.api.PackDto
import com.ikanasinn.stikerin.core.sync.api.SavePackDto
import com.ikanasinn.stikerin.core.sync.api.StikerinApi
import com.ikanasinn.stikerin.core.sync.api.UploadRequestDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** What one sync did. */
data class SyncReport(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val deleted: Int = 0,
    /** Packs kept twice because they changed on this phone and on the server. */
    val conflicts: Int = 0,
    /** Packs that could not be synced this time; the next sync tries them again. */
    val failed: Int = 0,
)

/** Where the last pull stopped; null = never pulled. */
interface SyncCursorStore {
    suspend fun cursor(): String?
    suspend fun setCursor(cursor: String?)
}

/**
 * One backup sync: send deletions, pull what changed on the server, then push what changed on
 * this phone. Files go up before the pack that points to them.
 *
 * Conflicts follow the API's rules: when a pack changed on both sides, the server copy keeps the
 * pack and the phone's version is kept as a new pack named by [conflictName]. A pack deleted on
 * another phone but changed here is kept as a new pack too.
 *
 * Network errors propagate (the worker retries later). A pack the API rejects is counted in
 * [SyncReport.failed] and the others go on.
 */
class SyncEngine(
    private val store: PackSyncStore,
    private val api: StikerinApi,
    private val fonts: FontRepository,
    private val cursors: SyncCursorStore,
    private val stagingDir: File,
    private val conflictName: (String) -> String,
) {
    private var report = SyncReport()

    /**
     * Packs not pushed in this run: those that failed while pulling (pushing them would only fail
     * again) and those edited while pulling (decided again, with the server's copy, next time).
     */
    private val notToPush = mutableSetOf<String>()

    suspend fun sync(): SyncReport {
        report = SyncReport()
        notToPush.clear()
        try {
            pushDeletions()
            pull()
            push()
        } finally {
            stagingDir.deleteRecursively()
        }
        return report
    }

    private suspend fun pushDeletions() {
        store.deletedPackIds().forEach { id ->
            try {
                api.deletePack(id)
            } catch (e: ApiException.NotFound) {
                // Already gone on the server.
            }
            store.forgetDeletedPack(id)
            report = report.copy(deleted = report.deleted + 1)
        }
    }

    private suspend fun pull() {
        val changes = api.packsChangedSince(cursors.cursor())
        var failures = 0
        var deferred = 0
        for (remote in changes.packs) {
            val local = store.syncStates().firstOrNull { it.id == remote.id }
            try {
                applyPulled(remote, local)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LocalChangedException) {
                // Edited on this phone meanwhile: decided again on the next sync.
                deferred++
                notToPush += remote.id
            } catch (e: RestoreException) {
                failures++
                notToPush += remote.id
            } catch (e: ApiException) {
                if (e is ApiException.Unauthorized || e is ApiException.Forbidden) throw e
                failures++
                notToPush += remote.id
            }
        }
        report = report.copy(failed = report.failed + failures)
        // A pack that failed or was skipped is pulled again next time.
        if (failures == 0 && deferred == 0) cursors.setCursor(changes.nextSince)
    }

    private suspend fun applyPulled(remote: PackDto, local: PackSyncState?) {
        if (remote.utcDeletedDate != null) {
            if (local == null) return
            if (local.hasLocalChanges && local.remoteVersion != null) {
                // Deleted elsewhere, edited here: keep this phone's version as a new pack.
                store.replaceWithCopy(remote.id, local.version)
                report = report.copy(conflicts = report.conflicts + 1)
            } else {
                store.deleteLocal(remote.id, local.version)
            }
            report = report.copy(deleted = report.deleted + 1)
            return
        }
        when {
            local == null -> restore(remote, expectedVersion = null)
            local.remoteVersion == remote.version -> Unit
            !local.hasLocalChanges -> restore(remote, expectedVersion = local.version)
            else -> {
                val pack = store.readPack(remote.id)?.pack ?: throw LocalChangedException(remote.id)
                if (sameContent(pack, remote)) {
                    // This phone's save reached the server but its answer did not reach the phone.
                    store.markSynced(remote.id, local.version, remote.version)
                } else {
                    keepBoth(remote, local.version)
                }
            }
        }
    }

    private suspend fun push() {
        for (state in store.syncStates().filter { it.hasLocalChanges && it.id !in notToPush }) {
            try {
                pushPack(state.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.QuotaExceeded) {
                // Nothing else fits either; the user sees it in the backup status.
                throw e
            } catch (e: LocalChangedException) {
                // Changed on this phone meanwhile: pushed on the next sync.
            } catch (e: ApiException.BadRequest) {
                report = report.copy(failed = report.failed + 1)
            } catch (e: RestoreException) {
                report = report.copy(failed = report.failed + 1)
            }
        }
    }

    /** Pushes pack [id]; a pack moved to a new id is pushed under that id once, in the same run. */
    private suspend fun pushPack(id: String, moved: Boolean = false) {
        val local = store.readPack(id) ?: return
        val state = local.state
        val body = toSaveDto(local.pack, state.remoteVersion)
        val saved = try {
            if (state.remoteVersion == null) api.createPack(body) else api.updatePack(body)
        } catch (e: ApiException.Conflict) {
            val newId = resolvePushConflict(local.pack, state.version)
            if (newId != null && !moved) pushPack(newId, moved = true)
            return
        } catch (e: ApiException.NotFound) {
            // Deleted on another phone meanwhile: keep this phone's version as a new pack.
            val newId = store.replaceWithCopy(id, state.version)
            report = report.copy(conflicts = report.conflicts + 1)
            if (!moved) pushPack(newId, moved = true)
            return
        }
        store.markSynced(id, state.version, saved.version)
        report = report.copy(uploaded = report.uploaded + 1)
    }

    /**
     * The server refused the save: the pack changed there, or its id is taken. Returns the pack's
     * new id when it had to move to one.
     */
    private suspend fun resolvePushConflict(pack: BackupPack, localVersion: Int): String? {
        val remote = try {
            api.getPack(pack.id)
        } catch (e: ApiException.NotFound) {
            null
        }
        if (remote == null) {
            // The id is taken (e.g. a pack of another account, or deleted on the server): a new id.
            val newId = store.replaceWithCopy(pack.id, localVersion)
            report = report.copy(conflicts = report.conflicts + 1)
            return newId
        }
        if (sameContent(pack, remote)) {
            // An earlier save went through but its answer was lost: nothing to resolve.
            store.markSynced(pack.id, localVersion, remote.version)
        } else {
            keepBoth(remote, localVersion)
        }
        return null
    }

    /**
     * The pack changed on both sides: this phone's version is kept as a new pack named by
     * [conflictName] and the pack itself becomes the server's copy. If the server's copy cannot
     * be applied, the new pack is removed again, so a retry never piles up copies.
     */
    private suspend fun keepBoth(remote: PackDto, localVersion: Int) {
        val name = store.readPack(remote.id)?.pack?.name ?: throw LocalChangedException(remote.id)
        val copyId = store.copyAsNewPack(remote.id, conflictName(name)) ?: throw LocalChangedException(remote.id)
        try {
            restore(remote, expectedVersion = localVersion)
        } catch (e: Exception) {
            withContext(NonCancellable) {
                runCatching { store.deleteLocal(copyId, expectedVersion = 1) }
            }
            throw e
        }
        report = report.copy(conflicts = report.conflicts + 1)
    }

    /**
     * Whether the server's [remote] is exactly what this phone would send for [pack], judged by
     * the files this phone uploaded. False whenever in doubt.
     */
    private suspend fun sameContent(pack: BackupPack, remote: PackDto): Boolean {
        val ids = mutableMapOf<String, String>()
        suspend fun known(path: String?) {
            if (path != null && path !in ids) store.remoteFile(path)?.let { ids[path] = it.id }
        }
        val fontRefs = mutableMapOf<String, ImportedFontRef>()
        known(pack.trayPath)
        for (sticker in pack.stickers) {
            known(
                when (val source = sticker.source) {
                    is StickerSource.Image -> source.path
                    is StickerSource.Animated -> source.path
                },
            )
            known(sticker.maskPath)
            for (layer in sticker.layers) {
                when (layer) {
                    is Layer.Image -> {
                        known(layer.path)
                        known(layer.maskPath)
                    }
                    is Layer.Text -> if (layer.fontId !in fontRefs) {
                        val font = fonts.importedFont(layer.fontId) ?: continue
                        val fileId = store.remoteFile(font.file.path)?.id ?: continue
                        fontRefs[layer.fontId] = ImportedFontRef(fileId, font.name)
                    }
                }
            }
        }
        val mine = BackupMapper.toSaveDto(pack, baseVersion = null, fileId = ids::get, font = fontRefs::get)
        val theirs = SavePackDto(
            id = remote.id,
            name = remote.name,
            author = remote.author,
            isAnimated = remote.isAnimated,
            trayFileId = remote.trayFileId,
            stickers = remote.stickers,
        )
        return mine == theirs
    }

    private suspend fun restore(remote: PackDto, expectedVersion: Int?) {
        stagingDir.mkdirs()
        val files = mutableMapOf<String, String>()
        val remoteFiles = mutableMapOf<String, RemoteFile>()
        for (fileId in BackupMapper.fileIds(remote)) {
            val download = api.downloadUrl(fileId)
            val target = File(stagingDir, fileId.filter { it.isLetterOrDigit() || it == '-' })
            api.download(download.downloadUrl, target)
            files[fileId] = target.path
            remoteFiles[target.path] = RemoteFile(fileId, download.file.sha256)
        }
        BackupMapper.fonts(remote).forEach { (fontId, ref) ->
            val path = files[ref.fileId] ?: return@forEach
            fonts.restoreImported(fontId, ref.name, File(path).readBytes())
        }
        BackupMapper.fontIds(remote).filter { FontIds.googleFamily(it) != null }.forEach { fonts.download(it) }
        val pack = BackupMapper.toBackupPack(remote, files) ?: throw RestoreException("Pack ${remote.id} is missing files")
        store.applyRemote(pack, remote.version, remoteFiles, expectedVersion)
        report = report.copy(downloaded = report.downloaded + 1)
    }

    /** Uploads every file of [pack] that the server does not have yet, then builds its body. */
    private suspend fun toSaveDto(pack: BackupPack, baseVersion: Int?): SavePackDto {
        val ids = mutableMapOf<String, String>()
        suspend fun upload(path: String?, kind: String) {
            if (path == null || path in ids) return
            uploadFile(path, kind)?.let { ids[path] = it }
        }
        upload(pack.trayPath, FileKinds.TRAY)
        val fontRefs = mutableMapOf<String, ImportedFontRef>()
        for (sticker in pack.stickers) {
            val sourcePath = when (val source = sticker.source) {
                is StickerSource.Image -> source.path
                is StickerSource.Animated -> source.path
            }
            upload(sourcePath, FileKinds.SOURCE)
            upload(sticker.maskPath, FileKinds.MASK)
            for (layer in sticker.layers) {
                when (layer) {
                    is Layer.Image -> {
                        upload(layer.path, FileKinds.LAYER_IMAGE)
                        upload(layer.maskPath, FileKinds.MASK)
                    }
                    is Layer.Text -> if (layer.fontId !in fontRefs) {
                        val font = fonts.importedFont(layer.fontId) ?: continue
                        val fileId = uploadFile(font.file.path, FileKinds.FONT) ?: continue
                        fontRefs[layer.fontId] = ImportedFontRef(fileId, font.name)
                    }
                }
            }
        }
        return BackupMapper.toSaveDto(pack, baseVersion, ids::get, fontRefs::get)
    }

    /** The server id of the file at [path], uploading it if needed; null when the file is missing. */
    private suspend fun uploadFile(path: String, kind: String): String? {
        store.remoteFile(path)?.let { return it.id }
        val file = File(path)
        if (!file.isFile) return null
        val sha256 = sha256(file)
        val upload = api.requestUpload(UploadRequestDto(kind, file.length(), sha256))
        if (!upload.alreadyUploaded) {
            val url = upload.uploadUrl ?: throw IOException("No upload URL")
            api.upload(url, file)
            api.confirm(upload.file.id)
        }
        store.rememberRemoteFile(path, RemoteFile(upload.file.id, sha256))
        return upload.file.id
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
    }
}
