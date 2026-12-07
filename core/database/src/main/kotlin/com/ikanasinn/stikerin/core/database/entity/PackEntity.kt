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
    /** [version] at the last successful backup sync; null = never synced. Differs from [version] = changed since. */
    @ColumnInfo(name = "synced_version") val syncedVersion: Int? = null,
    /** The server's version of this pack; null = not on the server yet. */
    @ColumnInfo(name = "remote_version") val remoteVersion: Int? = null,
    /**
     * The identifier WhatsApp knows this pack by, when it is not [id]: packs made before ids
     * became UUIDv7 got a new id but keep their old identifier, so WhatsApp still finds them.
     */
    @ColumnInfo(name = "whatsapp_identifier") val whatsappIdentifier: String? = null,
)
