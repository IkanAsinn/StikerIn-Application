package com.ikanasinn.stikerin.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.dao.SyncDao
import com.ikanasinn.stikerin.core.database.entity.DeletedPackEntity
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity
import com.ikanasinn.stikerin.core.database.entity.SyncFileEntity

@Database(
    entities = [PackEntity::class, StickerEntity::class, SyncFileEntity::class, DeletedPackEntity::class],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        // v2: packs.tray_sticker_id
        AutoMigration(from = 1, to = 2),
        // v3: backup sync (packs.synced_version/remote_version, sync_files, sync_deleted_packs)
        AutoMigration(from = 2, to = 3),
        // v4: stickers.auto_fit (existing rows get 1)
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class StikerinDatabase : RoomDatabase() {
    abstract fun packDao(): PackDao
    abstract fun stickerDao(): StickerDao
    abstract fun syncDao(): SyncDao
}
