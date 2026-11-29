package com.ikanasinn.stikerin.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity

@Database(
    entities = [PackEntity::class, StickerEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class StikerinDatabase : RoomDatabase() {
    abstract fun packDao(): PackDao
    abstract fun stickerDao(): StickerDao
}
