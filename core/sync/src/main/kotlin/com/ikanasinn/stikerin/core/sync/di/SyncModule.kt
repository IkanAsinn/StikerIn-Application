package com.ikanasinn.stikerin.core.sync.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.WorkManager
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.repository.Clock
import com.ikanasinn.stikerin.core.data.repository.LegacyIdMigration
import com.ikanasinn.stikerin.core.data.sync.PackSyncStore
import com.ikanasinn.stikerin.core.fonts.FontRepository
import com.ikanasinn.stikerin.core.sync.BackupManager
import com.ikanasinn.stikerin.core.sync.DefaultBackupManager
import com.ikanasinn.stikerin.core.sync.R
import com.ikanasinn.stikerin.core.sync.SyncConfig
import com.ikanasinn.stikerin.core.sync.api.OkHttpStikerinApi
import com.ikanasinn.stikerin.core.sync.api.StikerinApi
import com.ikanasinn.stikerin.core.sync.auth.AppAuthRepository
import com.ikanasinn.stikerin.core.sync.auth.AuthRepository
import com.ikanasinn.stikerin.core.sync.auth.AuthStateStore
import com.ikanasinn.stikerin.core.sync.auth.KeystoreTokenCipher
import com.ikanasinn.stikerin.core.sync.engine.SyncEngine
import com.ikanasinn.stikerin.core.sync.work.SyncRunner
import com.ikanasinn.stikerin.core.sync.work.SyncScheduler
import com.ikanasinn.stikerin.core.sync.work.SyncStatusStore
import com.ikanasinn.stikerin.core.sync.work.WorkManagerSyncScheduler
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

private val Context.backupDataStore: DataStore<Preferences> by preferencesDataStore(name = "backup")

/** The backup sync. The app module provides [SyncConfig]. */
@Module
@InstallIn(SingletonComponent::class)
object SyncModule {
    @Provides
    @Singleton
    fun provideAuthRepository(@ApplicationContext context: Context, config: SyncConfig): AuthRepository =
        AppAuthRepository(context, config, AuthStateStore(File(context.filesDir, "backup/auth.bin"), KeystoreTokenCipher()))

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        // Videos can be large: the read timeout is per read, not for the whole transfer.
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideApi(
        config: SyncConfig,
        client: OkHttpClient,
        auth: AuthRepository,
        @IoDispatcher io: CoroutineDispatcher,
    ): StikerinApi = OkHttpStikerinApi(config.apiBaseUrl, client, { force -> auth.accessToken(force) }, io)

    @Provides
    @Singleton
    fun provideStatusStore(@ApplicationContext context: Context): SyncStatusStore =
        SyncStatusStore(context.backupDataStore)

    @Provides
    fun provideEngine(
        @ApplicationContext context: Context,
        store: PackSyncStore,
        api: StikerinApi,
        fonts: FontRepository,
        status: SyncStatusStore,
    ): SyncEngine = SyncEngine(
        store = store,
        api = api,
        fonts = fonts,
        cursors = status,
        stagingDir = File(context.cacheDir, "backup-staging"),
        conflictName = { name -> context.getString(R.string.sync_conflict_name, name).take(MAX_PACK_NAME) },
    )

    /** One per process: the runner keeps two sync runs from overlapping. */
    @Provides
    @Singleton
    fun provideRunner(
        auth: AuthRepository,
        engine: SyncEngine,
        api: StikerinApi,
        store: PackSyncStore,
        status: SyncStatusStore,
        clock: Clock,
        idMigration: LegacyIdMigration,
    ): SyncRunner = SyncRunner(auth, engine, api, store, status, clock, idMigration.finished)

    @Provides
    @Singleton
    fun provideScheduler(@ApplicationContext context: Context): SyncScheduler =
        WorkManagerSyncScheduler(WorkManager.getInstance(context))

    @Provides
    @Singleton
    fun provideBackupManager(
        config: SyncConfig,
        auth: AuthRepository,
        store: PackSyncStore,
        status: SyncStatusStore,
        scheduler: SyncScheduler,
        api: StikerinApi,
    ): BackupManager = DefaultBackupManager(config, auth, store, status, scheduler, api)

    private const val CONNECT_TIMEOUT_SECONDS = 20L
    private const val READ_TIMEOUT_SECONDS = 60L

    /** The API's limit on pack names. */
    private const val MAX_PACK_NAME = 128
}
