package com.ikanasinn.stikerin.core.sync

import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.LocalBackupPack
import com.ikanasinn.stikerin.core.data.sync.LocalChangedException
import com.ikanasinn.stikerin.core.data.sync.PackSyncState
import com.ikanasinn.stikerin.core.data.sync.PackSyncStore
import com.ikanasinn.stikerin.core.data.sync.RemoteFile
import com.ikanasinn.stikerin.core.data.sync.RestoreException
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.sync.api.ApiException
import com.ikanasinn.stikerin.core.sync.api.DownloadDto
import com.ikanasinn.stikerin.core.sync.api.FileDto
import com.ikanasinn.stikerin.core.sync.api.PackChangesDto
import com.ikanasinn.stikerin.core.sync.api.PackDto
import com.ikanasinn.stikerin.core.sync.api.SavePackDto
import com.ikanasinn.stikerin.core.sync.api.StikerinApi
import com.ikanasinn.stikerin.core.sync.api.UploadDto
import com.ikanasinn.stikerin.core.sync.api.UploadRequestDto
import com.ikanasinn.stikerin.core.sync.api.UserDto
import com.ikanasinn.stikerin.core.sync.engine.SyncCursorStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.io.File
import java.security.MessageDigest

/** An in-memory backup server with the API's rules (versions, tombstones, conflicts). */
class FakeStikerinApi : StikerinApi {
    private var clock = 0
    private val packs = mutableMapOf<String, Pair<PackDto, Int>>()
    val files = mutableMapOf<String, ByteArray>()
    private val shas = mutableMapOf<String, String>()
    private val pendingUploads = mutableMapOf<String, String>()
    var uploads = 0
    var quotaFull = false
    var deleted = mutableListOf<String>()
    var accountDeleted = false

    /** The server saves, but its answer never reaches the phone (a dropped connection). */
    var loseSaveResponses = false

    /** Runs while a pack is being created, before the server answers (e.g. the user deletes it). */
    var duringCreate: (String) -> Unit = {}

    /** The server's id of the signed-in user. */
    var userId = "me"

    /** When set, pulls wait for it; [activePulls] counts pulls running at once. */
    var pullGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var activePulls = 0
    var maxActivePulls = 0

    fun pack(id: String): PackDto? = packs[id]?.first

    /** A change made on "another phone". */
    fun put(pack: PackDto) {
        packs[pack.id] = pack to ++clock
    }

    override suspend fun me() = UserDto(userId, quotaBytes = 1000, usedBytes = files.values.sumOf { it.size.toLong() })

    override suspend fun packsChangedSince(since: String?): PackChangesDto {
        activePulls++
        maxActivePulls = maxOf(maxActivePulls, activePulls)
        try {
            pullGate?.await()
        } finally {
            activePulls--
        }
        val from = since?.toInt() ?: 0
        return PackChangesDto(packs.values.filter { it.second > from }.map { it.first }, clock.toString())
    }

    override suspend fun getPack(id: String): PackDto =
        packs[id]?.first?.takeIf { it.utcDeletedDate == null } ?: throw ApiException.NotFound(null)

    override suspend fun createPack(pack: SavePackDto): PackDto {
        if (packs.containsKey(pack.id)) throw ApiException.Conflict(null)
        checkFiles(pack)
        duringCreate(pack.id)
        return answer(save(pack, version = 1))
    }

    override suspend fun updatePack(pack: SavePackDto): PackDto {
        val current = packs[pack.id]?.first?.takeIf { it.utcDeletedDate == null } ?: throw ApiException.NotFound(null)
        if (current.version != pack.baseVersion) throw ApiException.Conflict(null)
        checkFiles(pack)
        return answer(save(pack, version = current.version + 1))
    }

    private fun answer(saved: PackDto): PackDto {
        if (loseSaveResponses) throw java.io.IOException("connection reset")
        return saved
    }

    override suspend fun deletePack(id: String) {
        val current = packs[id]?.first?.takeIf { it.utcDeletedDate == null } ?: throw ApiException.NotFound(null)
        deleted += id
        put(current.copy(version = current.version + 1, utcDeletedDate = "2026-12-07T00:00:00Z", stickers = emptyList()))
    }

    override suspend fun requestUpload(request: UploadRequestDto): UploadDto {
        if (quotaFull) throw ApiException.QuotaExceeded(null)
        shas.entries.firstOrNull { it.value == request.sha256 }?.let { existing ->
            return UploadDto(FileDto(existing.key, request.sizeBytes, request.sha256), alreadyUploaded = true)
        }
        val id = Ids.newId()
        pendingUploads[id] = request.sha256
        return UploadDto(FileDto(id, request.sizeBytes, request.sha256), alreadyUploaded = false, uploadUrl = "put:$id")
    }

    override suspend fun upload(url: String, file: File) {
        uploads++
        files[url.removePrefix("put:")] = file.readBytes()
    }

    override suspend fun confirm(fileId: String): FileDto {
        val bytes = files[fileId] ?: throw ApiException.BadRequest(null, emptyList())
        shas[fileId] = pendingUploads.remove(fileId)!!
        return FileDto(fileId, bytes.size.toLong(), shas.getValue(fileId))
    }

    /** A file uploaded by "another phone". */
    fun addFile(bytes: ByteArray): String {
        val id = Ids.newId()
        files[id] = bytes
        shas[id] = sha256(bytes)
        return id
    }

    override suspend fun downloadUrl(fileId: String): DownloadDto {
        val bytes = files[fileId] ?: throw ApiException.NotFound(null)
        return DownloadDto(FileDto(fileId, bytes.size.toLong(), shas.getValue(fileId)), "get:$fileId")
    }

    override suspend fun download(url: String, target: File) {
        target.parentFile?.mkdirs()
        target.writeBytes(files.getValue(url.removePrefix("get:")))
    }

    override suspend fun deleteAccount() {
        accountDeleted = true
    }

    private fun checkFiles(pack: SavePackDto) {
        val ids = listOfNotNull(pack.trayFileId) + pack.stickers.flatMap { listOfNotNull(it.sourceFileId, it.maskFileId) }
        if (ids.any { it !in shas }) throw ApiException.BadRequest("File not available", emptyList())
    }

    private fun save(pack: SavePackDto, version: Int): PackDto {
        val dto = PackDto(pack.id, pack.name, pack.author, pack.isAnimated, pack.trayFileId, version, null, pack.stickers)
        put(dto)
        return dto
    }

    companion object {
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** An in-memory phone: packs with versions, files on disk under [root]. */
class FakePackSyncStore(private val root: File) : PackSyncStore {
    data class Entry(
        val pack: BackupPack,
        val version: Int,
        val syncedVersion: Int?,
        val remoteVersion: Int?,
        val whatsAppIdentifier: String? = null,
    )

    val packs = MutableStateFlow<Map<String, Entry>>(emptyMap())
    val deleted = mutableSetOf<String>()
    private val remoteFiles = mutableMapOf<String, RemoteFile>()
    var failRestoreOf: String? = null
    val applied = mutableListOf<String>()

    /** Runs at the start of applyRemote, like a user edit made while the pack's files download. */
    var beforeApply: suspend (String) -> Unit = {}

    /** Creates or edits a pack on "this phone" (bumps its version). */
    fun edit(pack: BackupPack) {
        val current = packs.value[pack.id]
        packs.value = packs.value + (pack.id to Entry(pack, (current?.version ?: 0) + 1, current?.syncedVersion, current?.remoteVersion))
    }

    fun deleteOnPhone(id: String) {
        val entry = packs.value[id] ?: return
        if (entry.remoteVersion != null) deleted += id
        packs.value = packs.value - id
    }

    /** A file in the phone's storage. */
    fun file(name: String, bytes: ByteArray): String = File(root, name).apply {
        parentFile?.mkdirs()
        writeBytes(bytes)
    }.path

    override fun observeSyncStates(): Flow<List<PackSyncState>> = packs.map { map -> map.values.map { it.state() } }

    override fun observePendingChangeCount(): Flow<Int> =
        packs.map { map -> map.values.count { it.state().hasLocalChanges } + deleted.size }

    override suspend fun syncStates() = packs.value.values.map { it.state() }

    override suspend fun readPack(id: String) = packs.value[id]?.let { LocalBackupPack(it.pack, it.state()) }

    override suspend fun markSynced(id: String, localVersion: Int, remoteVersion: Int) {
        val entry = packs.value[id]
        if (entry == null) {
            deleted += id
            return
        }
        packs.value = packs.value + (id to entry.copy(syncedVersion = localVersion, remoteVersion = remoteVersion))
    }

    override suspend fun deletedPackIds() = deleted.toList()

    override suspend fun forgetDeletedPack(id: String) {
        deleted -= id
    }

    override suspend fun applyRemote(
        pack: BackupPack,
        remoteVersion: Int,
        remoteFiles: Map<String, RemoteFile>,
        expectedVersion: Int?,
    ) {
        beforeApply(pack.id)
        if (pack.id == failRestoreOf) throw RestoreException("broken")
        val current = packs.value[pack.id]
        if (current?.version != expectedVersion || (current == null && pack.id in deleted)) {
            throw LocalChangedException(pack.id)
        }
        // Like the real store: files move into the pack's own storage.
        fun place(path: String): String {
            val target = File(root, "${pack.id}/${File(path).name}")
            File(path).copyTo(target, overwrite = true)
            remoteFiles[path]?.let { this.remoteFiles[target.path] = it }
            return target.path
        }
        val placed = pack.copy(
            trayPath = pack.trayPath?.let(::place),
            stickers = pack.stickers.map { sticker ->
                sticker.copy(
                    source = when (val src = sticker.source) {
                        is StickerSource.Image -> src.copy(path = place(src.path))
                        is StickerSource.Gif -> src.copy(path = place(src.path))
                        is StickerSource.Video -> src.copy(path = place(src.path))
                    },
                    maskPath = sticker.maskPath?.let(::place),
                    layers = sticker.layers.map { layer ->
                        if (layer is Layer.Image) layer.copy(path = place(layer.path), maskPath = layer.maskPath?.let(::place)) else layer
                    },
                )
            },
        )
        val version = (current?.version ?: 0) + 1
        packs.value = packs.value + (pack.id to Entry(placed, version, version, remoteVersion, current?.whatsAppIdentifier))
        applied += pack.id
    }

    override suspend fun deleteLocal(id: String, expectedVersion: Int) {
        if (packs.value[id]?.version != expectedVersion) throw LocalChangedException(id)
        packs.value = packs.value - id
        deleted -= id
    }

    override suspend fun copyAsNewPack(id: String, name: String): String? {
        val entry = packs.value[id] ?: return null
        return insertCopy(entry, name, whatsAppIdentifier = null)
    }

    override suspend fun replaceWithCopy(id: String, expectedVersion: Int): String {
        val entry = packs.value[id]?.takeIf { it.version == expectedVersion } ?: throw LocalChangedException(id)
        val newId = insertCopy(entry, entry.pack.name, whatsAppIdentifier = entry.whatsAppIdentifier ?: id)
        packs.value = packs.value - id
        deleted -= id
        return newId
    }

    private fun insertCopy(entry: Entry, name: String, whatsAppIdentifier: String?): String {
        val newId = Ids.newId()
        val copy = entry.pack.copy(
            id = newId,
            name = name,
            stickers = entry.pack.stickers.map { it.copy(id = Ids.newId()) },
        )
        packs.value = packs.value + (newId to Entry(copy, 1, null, null, whatsAppIdentifier))
        return newId
    }

    override suspend fun remoteFile(path: String) = remoteFiles[path]

    override suspend fun rememberRemoteFile(path: String, file: RemoteFile) {
        remoteFiles[path] = file
    }

    override suspend fun resetSyncState() {
        packs.value = packs.value.mapValues { it.value.copy(syncedVersion = null, remoteVersion = null) }
        remoteFiles.clear()
        deleted.clear()
    }

    private fun Entry.state() = PackSyncState(pack.id, version, syncedVersion, remoteVersion)
}

class FakeCursorStore(var value: String? = null) : SyncCursorStore {
    override suspend fun cursor() = value

    override suspend fun setCursor(cursor: String?) {
        value = cursor
    }
}
