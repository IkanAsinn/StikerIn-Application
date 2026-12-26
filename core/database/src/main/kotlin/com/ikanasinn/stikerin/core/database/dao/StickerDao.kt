package com.ikanasinn.stikerin.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.ikanasinn.stikerin.core.database.entity.StickerEntity

@Dao
interface StickerDao {
    @Query("SELECT * FROM stickers WHERE pack_id = :packId ORDER BY sort_order")
    suspend fun getForPack(packId: String): List<StickerEntity>

    @Query("SELECT * FROM stickers WHERE pack_id = :packId ORDER BY sort_order")
    fun getForPackBlocking(packId: String): List<StickerEntity>

    @Query("SELECT * FROM stickers WHERE id = :id")
    suspend fun get(id: String): StickerEntity?

    @Query("SELECT COUNT(*) FROM stickers WHERE pack_id = :packId")
    suspend fun count(packId: String): Int

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM stickers WHERE pack_id = :packId")
    suspend fun maxOrder(packId: String): Int

    @Insert
    suspend fun insert(sticker: StickerEntity)

    /** For restoring a sticker from the backup: inserts it, or replaces the row with the same id. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(sticker: StickerEntity)

    @Query("UPDATE stickers SET emojis_json = :emojisJson WHERE id = :id")
    suspend fun updateEmojis(id: String, emojisJson: String)

    /** Returns the number of rows changed: 0 when the sticker was deleted meanwhile. */
    @Query(
        "UPDATE stickers SET source_json = :sourceJson, mask_path = :maskPath, keep_background = :keepBackground, " +
            "layers_json = :layersJson, effect_json = :effectJson, auto_fit = :autoFit, " +
            "rendered_path = :renderedPath WHERE id = :id",
    )
    suspend fun updateContent(
        id: String,
        sourceJson: String,
        maskPath: String?,
        keepBackground: Boolean,
        layersJson: String,
        effectJson: String?,
        autoFit: Boolean,
        renderedPath: String,
    ): Int

    /** Points the sticker at a new render. Returns the rows changed: 0 when it was deleted meanwhile. */
    @Query("UPDATE stickers SET rendered_path = :renderedPath WHERE id = :id")
    suspend fun updateRenderedPath(id: String, renderedPath: String): Int

    @Query("UPDATE stickers SET sort_order = :order WHERE id = :id")
    suspend fun updateOrder(id: String, order: Int)

    @Transaction
    suspend fun reorder(orderedIds: List<String>) {
        orderedIds.forEachIndexed { index, id -> updateOrder(id, index) }
    }

    @Query("DELETE FROM stickers WHERE id = :id")
    suspend fun delete(id: String)
}
