package com.ikanasinn.stikerin.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import com.ikanasinn.stikerin.core.database.entity.DeletedPackEntity
import com.ikanasinn.stikerin.core.database.entity.SyncFileEntity

/** Bookkeeping for the optional backup sync. */
@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_files WHERE path = :path")
    suspend fun getFile(path: String): SyncFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFile(file: SyncFileEntity)

    @Query("DELETE FROM sync_files WHERE path = :path")
    suspend fun deleteFile(path: String)

    @Query("SELECT * FROM sync_deleted_packs")
    suspend fun getDeletedPacks(): List<DeletedPackEntity>

    @Query("SELECT COUNT(*) FROM sync_deleted_packs")
    fun observeDeletedPackCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedPack(pack: DeletedPackEntity)

    @Query("DELETE FROM sync_deleted_packs WHERE id = :id")
    suspend fun deleteDeletedPack(id: String)

    @Query("SELECT EXISTS(SELECT 1 FROM sync_deleted_packs WHERE id = :id)")
    suspend fun isDeletedPack(id: String): Boolean

    /** Forgets everything about the server, e.g. after signing in with another account. */
    @Query("UPDATE packs SET synced_version = NULL, remote_version = NULL")
    suspend fun resetPacks()

    @Query("DELETE FROM sync_files")
    suspend fun clearFiles()

    @Query("DELETE FROM sync_deleted_packs")
    suspend fun clearDeletedPacks()
}
