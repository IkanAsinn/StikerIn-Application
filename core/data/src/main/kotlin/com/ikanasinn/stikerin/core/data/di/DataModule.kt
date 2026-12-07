package com.ikanasinn.stikerin.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.FileFrameSourceFactory
import com.ikanasinn.stikerin.core.data.render.FrameSourceFactory
import com.ikanasinn.stikerin.core.data.repository.DataStoreUserPreferencesRepository
import com.ikanasinn.stikerin.core.data.repository.OfflinePackRepository
import com.ikanasinn.stikerin.core.data.repository.OfflineStickerRepository
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.data.repository.StickerRepository
import com.ikanasinn.stikerin.core.data.repository.UserPreferencesRepository
import com.ikanasinn.stikerin.core.data.sync.OfflinePackSyncStore
import com.ikanasinn.stikerin.core.data.sync.PackSyncStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

/** For CPU-heavy work such as rendering previews. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

private val Context.preferences: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds
    @Singleton
    abstract fun bindPackRepository(impl: OfflinePackRepository): PackRepository

    @Binds
    @Singleton
    abstract fun bindStickerRepository(impl: OfflineStickerRepository): StickerRepository

    @Binds
    @Singleton
    abstract fun bindPackSyncStore(impl: OfflinePackSyncStore): PackSyncStore

    @Binds
    abstract fun bindFrameSourceFactory(impl: FileFrameSourceFactory): FrameSourceFactory

    @Binds
    @Singleton
    abstract fun bindUserPreferences(impl: DataStoreUserPreferencesRepository): UserPreferencesRepository

    companion object {
        @Provides
        @IoDispatcher
        fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

        @Provides
        @DefaultDispatcher
        fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

        @Provides
        @Singleton
        fun provideFileStore(@ApplicationContext context: Context): FileStore =
            FileStore(File(context.filesDir, "packs"))

        @Provides
        @Singleton
        fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            context.preferences
    }
}
