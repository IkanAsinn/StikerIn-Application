package id.stikerin.core.webp.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import id.stikerin.core.webp.StaticStickerEncoder
import id.stikerin.core.webp.StaticWebpEncoder
import id.stikerin.core.webp.TrayIconEncoder
import id.stikerin.core.webp.TrayIconMaker

@Module
@InstallIn(SingletonComponent::class)
internal abstract class WebpModule {
    @Binds
    abstract fun bindStaticEncoder(impl: StaticWebpEncoder): StaticStickerEncoder

    @Binds
    abstract fun bindTrayIconMaker(impl: TrayIconEncoder): TrayIconMaker
}
