package id.stikerin.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import id.stikerin.core.database.dao.PackDao
import id.stikerin.core.database.dao.StickerDao
import id.stikerin.core.database.entity.PackEntity
import id.stikerin.core.database.entity.StickerEntity

@Database(
    entities = [PackEntity::class, StickerEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class StikerinDatabase : RoomDatabase() {
    abstract fun packDao(): PackDao
    abstract fun stickerDao(): StickerDao
}
