package com.ikanasinn.stikerin.di

import com.ikanasinn.stikerin.BuildConfig
import com.ikanasinn.stikerin.core.sync.SyncConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun provideSyncConfig(): SyncConfig = SyncConfig(
        issuerUri = BuildConfig.BACKUP_AUTH_ISSUER,
        clientId = BuildConfig.BACKUP_AUTH_CLIENT_ID,
        redirectUri = "${BuildConfig.APPLICATION_ID}:/oauth2redirect",
        apiBaseUrl = BuildConfig.BACKUP_API_URL,
    )
}
