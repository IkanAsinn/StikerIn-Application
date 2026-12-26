package com.ikanasinn.stikerin.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.PackSyncStateEntity
import com.ikanasinn.stikerin.core.database.entity.PackWithStickersEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PackDao {
    @Transaction
    @Query("SELECT * FROM packs ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<PackWithStickersEntity>>

    @Transaction
    @Query("SELECT * FROM packs WHERE id = :id")
    fun observe(id: String): Flow<PackWithStickersEntity?>

    @Query("SELECT * FROM packs WHERE id = :id")
    suspend fun get(id: String): PackEntity?

    /** Blocking variants for the ContentProvider, which WhatsApp calls on a binder thread. */
    @Query("SELECT * FROM packs ORDER BY updated_at DESC")
    fun getAllBlocking(): List<PackEntity>

    @Query("SELECT * FROM packs WHERE COALESCE(whatsapp_identifier, id) = :identifier")
    fun getByWhatsAppIdBlocking(identifier: String): PackEntity?

    @Insert
    suspend fun insert(pack: PackEntity)

    @Update
    suspend fun update(pack: PackEntity)

    @Query("DELETE FROM packs WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE packs SET version = version + 1, updated_at = :now WHERE id = :id")
    suspend fun bumpVersion(id: String, now: Long)

    /**
     * For new renders of unchanged content: WhatsApp must load the pack again, but the user did not
     * edit it, so it keeps its place in the list (`updated_at`). A pack that was in sync stays in
     * sync, because renders are not backed up; otherwise two phones that both render a pack again
     * would report a conflict.
     */
    @Query(
        "UPDATE packs SET version = version + 1, " +
            "synced_version = CASE WHEN synced_version = version THEN version + 1 ELSE synced_version END " +
            "WHERE id = :id",
    )
    suspend fun bumpRenderVersion(id: String)

    @Query("SELECT * FROM packs")
    suspend fun getAll(): List<PackEntity>

    /** Observes only what decides whether a sync is needed. */
    @Query("SELECT id, version, synced_version, remote_version FROM packs")
    fun observeSyncStates(): Flow<List<PackSyncStateEntity>>

    /**
     * Records a successful sync of [localVersion]. A pack changed meanwhile has a newer version
     * and so stays "changed since the last sync".
     */
    @Query("UPDATE packs SET synced_version = :localVersion, remote_version = :remoteVersion WHERE id = :id")
    suspend fun markSynced(id: String, localVersion: Int, remoteVersion: Int): Int

    /** Partial updates bump `version` in SQL so a concurrent write never rolls it back. */
    @Query(
        "UPDATE packs SET name = :name, author = :author, version = version + 1, updated_at = :now WHERE id = :id",
    )
    suspend fun updateInfo(id: String, name: String, author: String, now: Long)

    @Query(
        "UPDATE packs SET tray_icon_path = :path, tray_sticker_id = :stickerId, version = version + 1, " +
            "updated_at = :now WHERE id = :id",
    )
    suspend fun setTrayIcon(id: String, path: String, stickerId: String?, now: Long): Int

    /** Repoints the tray file only while [stickerId] is still the tray source. No version bump. */
    @Query("UPDATE packs SET tray_icon_path = :path WHERE id = :id AND tray_sticker_id = :stickerId")
    suspend fun updateTrayPath(id: String, path: String, stickerId: String): Int

    /** Sets the tray icon only if the pack has none; returns the number of rows changed. */
    @Query(
        "UPDATE packs SET tray_icon_path = :path, tray_sticker_id = :stickerId " +
            "WHERE id = :id AND tray_icon_path IS NULL",
    )
    suspend fun setTrayIconIfMissing(id: String, path: String, stickerId: String): Int
}
