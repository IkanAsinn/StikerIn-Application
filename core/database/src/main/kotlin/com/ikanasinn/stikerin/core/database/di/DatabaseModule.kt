package com.ikanasinn.stikerin.core.database.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.ikanasinn.stikerin.core.database.RoomTransactionRunner
import com.ikanasinn.stikerin.core.database.StikerinDatabase
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.dao.SyncDao
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): StikerinDatabase =
        Room.databaseBuilder(context, StikerinDatabase::class.java, "stikerin.db").build()

    @Provides
    fun providePackDao(db: StikerinDatabase): PackDao = db.packDao()

    @Provides
    fun provideStickerDao(db: StikerinDatabase): StickerDao = db.stickerDao()

    @Provides
    fun provideSyncDao(db: StikerinDatabase): SyncDao = db.syncDao()

    @Provides
    fun provideTransactionRunner(db: StikerinDatabase): TransactionRunner = RoomTransactionRunner(db)
}
