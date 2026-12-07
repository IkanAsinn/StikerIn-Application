package com.ikanasinn.stikerin.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A pack deleted on this phone that the backup server still has; the next sync deletes it there. */
@Entity(tableName = "sync_deleted_packs")
data class DeletedPackEntity(
    @PrimaryKey val id: String,
)
