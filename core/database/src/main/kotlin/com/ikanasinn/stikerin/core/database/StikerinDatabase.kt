package com.ikanasinn.stikerin.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity

@Database(
    entities = [PackEntity::class, StickerEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // v2: packs.tray_sticker_id
        AutoMigration(from = 1, to = 2),
    ],
)
abstract class StikerinDatabase : RoomDatabase() {
    abstract fun packDao(): PackDao
    abstract fun stickerDao(): StickerDao
}
