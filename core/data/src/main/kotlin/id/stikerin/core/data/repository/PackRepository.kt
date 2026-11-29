package id.stikerin.core.data.repository

import android.graphics.BitmapFactory
import id.stikerin.core.data.di.IoDispatcher
import id.stikerin.core.data.file.FileStore
import id.stikerin.core.database.dao.PackDao
import id.stikerin.core.database.dao.StickerDao
import id.stikerin.core.database.entity.PackEntity
import id.stikerin.core.model.PackWithStickers
import id.stikerin.core.model.StickerPack
import id.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

interface PackRepository {
    fun observePacks(): Flow<List<PackWithStickers>>
    fun observePack(id: String): Flow<PackWithStickers?>
    suspend fun createPack(name: String, author: String): StickerPack
    suspend fun updatePackInfo(id: String, name: String, author: String)
    suspend fun deletePack(id: String)

    /** Renders the tray icon from a sticker's source. Returns false if it failed. */
    suspend fun setTrayIconFromSticker(packId: String, stickerId: String): Boolean

    /** Blocking reads for the WhatsApp ContentProvider (never call on the main thread). */
    fun getPacksBlocking(): List<PackWithStickers>
    fun getPackBlocking(id: String): PackWithStickers?
}

class OfflinePackRepository @Inject constructor(
    private val packDao: PackDao,
    private val stickerDao: StickerDao,
    private val fileStore: FileStore,
    private val trayIconMaker: TrayIconMaker,
    @IoDispatcher private val io: CoroutineDispatcher,
    private val clock: Clock,
) : PackRepository {

    override fun observePacks(): Flow<List<PackWithStickers>> =
        packDao.observeAll().map { list -> list.map { it.toModel() } }

    override fun observePack(id: String): Flow<PackWithStickers?> =
        packDao.observe(id).map { it?.toModel() }

    override suspend fun createPack(name: String, author: String): StickerPack = withContext(io) {
        val now = clock.now()
        val entity = PackEntity(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            author = author.trim(),
            isAnimated = false,
            trayIconPath = null,
            version = 1,
            createdAt = now,
            updatedAt = now,
        )
        packDao.insert(entity)
        fileStore.packDir(entity.id).mkdirs()
        entity.toModel()
    }

    override suspend fun updatePackInfo(id: String, name: String, author: String) = withContext(io) {
        val pack = packDao.get(id) ?: return@withContext
        packDao.update(
            pack.copy(
                name = name.trim(),
                author = author.trim(),
                version = pack.version + 1,
                updatedAt = clock.now(),
            ),
        )
    }

    override suspend fun deletePack(id: String) = withContext(io) {
        packDao.delete(id)
        fileStore.deletePack(id)
    }

    override suspend fun setTrayIconFromSticker(packId: String, stickerId: String): Boolean =
        withContext(io) {
            val pack = packDao.get(packId) ?: return@withContext false
            val sticker = stickerDao.get(stickerId)?.takeIf { it.packId == packId }
                ?: return@withContext false
            val source = fileStore.stickerSourceFile(packId, sticker.id)
            val bitmap = BitmapFactory.decodeFile(source.path) ?: return@withContext false
            val png = trayIconMaker.encode(bitmap) ?: return@withContext false
            val tray = fileStore.trayFile(packId)
            fileStore.writeAtomically(tray, png)
            packDao.update(
                pack.copy(
                    trayIconPath = tray.path,
                    version = pack.version + 1,
                    updatedAt = clock.now(),
                ),
            )
            true
        }

    override fun getPacksBlocking(): List<PackWithStickers> =
        packDao.getAllBlocking().map { pack ->
            PackWithStickers(pack.toModel(), stickerDao.getForPackBlocking(pack.id).map { it.toModel() })
        }

    override fun getPackBlocking(id: String): PackWithStickers? =
        packDao.getBlocking(id)?.let { pack ->
            PackWithStickers(pack.toModel(), stickerDao.getForPackBlocking(id).map { it.toModel() })
        }
}
