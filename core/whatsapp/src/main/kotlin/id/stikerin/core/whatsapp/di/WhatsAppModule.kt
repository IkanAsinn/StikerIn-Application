package id.stikerin.core.whatsapp.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import id.stikerin.core.whatsapp.PackChecker
import id.stikerin.core.whatsapp.PackExportChecker
import id.stikerin.core.whatsapp.WhatsAppExporter
import id.stikerin.core.whatsapp.WhatsAppGateway

@Module
@InstallIn(SingletonComponent::class)
internal abstract class WhatsAppModule {
    @Binds
    abstract fun bindGateway(impl: WhatsAppExporter): WhatsAppGateway

    @Binds
    abstract fun bindChecker(impl: PackExportChecker): PackChecker
}
