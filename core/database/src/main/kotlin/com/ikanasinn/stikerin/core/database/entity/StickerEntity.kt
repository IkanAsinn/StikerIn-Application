package com.ikanasinn.stikerin.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * JSON columns ([sourceJson], [layersJson], [emojisJson], [effectJson]) are encoded with
 * kotlinx.serialization by the data layer.
 */
@Entity(
    tableName = "stickers",
    foreignKeys = [
        ForeignKey(
            entity = PackEntity::class,
            parentColumns = ["id"],
            childColumns = ["pack_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("pack_id")],
)
data class StickerEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "pack_id") val packId: String,
    @ColumnInfo(name = "sort_order") val order: Int,
    @ColumnInfo(name = "source_json") val sourceJson: String,
    @ColumnInfo(name = "mask_path") val maskPath: String?,
    @ColumnInfo(name = "keep_background") val keepBackground: Boolean,
    @ColumnInfo(name = "layers_json") val layersJson: String,
    @ColumnInfo(name = "emojis_json") val emojisJson: String,
    @ColumnInfo(name = "effect_json") val effectJson: String?,
    @ColumnInfo(name = "rendered_path") val renderedPath: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Rows from before v4 get 1: every existing sticker is zoomed to its content. */
    @ColumnInfo(name = "auto_fit", defaultValue = "1") val autoFit: Boolean = true,
)
