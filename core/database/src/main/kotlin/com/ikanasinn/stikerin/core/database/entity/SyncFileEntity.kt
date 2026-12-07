package com.ikanasinn.stikerin.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A local file already uploaded to the backup server. [size] and [modifiedAt] tell whether the
 * file changed since, so unchanged files are neither hashed nor uploaded again.
 */
@Entity(tableName = "sync_files")
data class SyncFileEntity(
    @PrimaryKey val path: String,
    val size: Long,
    @ColumnInfo(name = "modified_at") val modifiedAt: Long,
    val sha256: String,
    @ColumnInfo(name = "remote_id") val remoteId: String,
)
