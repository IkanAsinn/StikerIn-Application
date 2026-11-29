package id.stikerin.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import id.stikerin.core.database.entity.PackEntity
import id.stikerin.core.database.entity.PackWithStickersEntity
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

    @Query("SELECT * FROM packs WHERE id = :id")
    fun getBlocking(id: String): PackEntity?

    @Insert
    suspend fun insert(pack: PackEntity)

    @Update
    suspend fun update(pack: PackEntity)

    @Query("DELETE FROM packs WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE packs SET version = version + 1, updated_at = :now WHERE id = :id")
    suspend fun bumpVersion(id: String, now: Long)
}
