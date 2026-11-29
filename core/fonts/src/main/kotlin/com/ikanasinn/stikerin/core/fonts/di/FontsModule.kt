package com.ikanasinn.stikerin.core.fonts.di

import android.content.Context
import com.ikanasinn.stikerin.core.fonts.FontRepository
import com.ikanasinn.stikerin.core.fonts.LocalFontRepository
import com.ikanasinn.stikerin.core.fonts.PlayServicesFontsProvider
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object FontsModule {
    @Provides
    @Singleton
    fun provideFontRepository(
        @ApplicationContext context: Context,
        provider: PlayServicesFontsProvider,
    ): FontRepository = LocalFontRepository(context, File(context.filesDir, "fonts"), provider, Dispatchers.IO)

    @Provides
    fun provideTypefaceResolver(repository: FontRepository): TypefaceResolver = repository
}
