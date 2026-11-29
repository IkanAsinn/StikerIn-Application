package com.ikanasinn.stikerin.core.webp.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import com.ikanasinn.stikerin.core.webp.AnimatedStickerEncoder
import com.ikanasinn.stikerin.core.webp.NativeAnimatedWebpEncoder
import com.ikanasinn.stikerin.core.webp.StaticStickerEncoder
import com.ikanasinn.stikerin.core.webp.StaticWebpEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconMaker

@Module
@InstallIn(SingletonComponent::class)
internal abstract class WebpModule {
    @Binds
    abstract fun bindStaticEncoder(impl: StaticWebpEncoder): StaticStickerEncoder

    @Binds
    abstract fun bindAnimatedEncoder(impl: NativeAnimatedWebpEncoder): AnimatedStickerEncoder

    @Binds
    abstract fun bindTrayIconMaker(impl: TrayIconEncoder): TrayIconMaker
}
