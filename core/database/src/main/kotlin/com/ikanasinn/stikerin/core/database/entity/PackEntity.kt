package com.ikanasinn.stikerin.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "packs")
data class PackEntity(
    @PrimaryKey val id: String,
    val name: String,
    val author: String,
    @ColumnInfo(name = "is_animated") val isAnimated: Boolean,
    @ColumnInfo(name = "tray_icon_path") val trayIconPath: String?,
    val version: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** The sticker the tray icon was made from, so the tray can follow edits to it. */
    @ColumnInfo(name = "tray_sticker_id") val trayStickerId: String? = null,
)
