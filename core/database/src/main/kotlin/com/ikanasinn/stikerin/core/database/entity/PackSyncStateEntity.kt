package com.ikanasinn.stikerin.core.database.entity

import androidx.room.ColumnInfo

data class PackSyncStateEntity(
    val id: String,
    val version: Int,
    @ColumnInfo(name = "synced_version") val syncedVersion: Int?,
    @ColumnInfo(name = "remote_version") val remoteVersion: Int?,
)
