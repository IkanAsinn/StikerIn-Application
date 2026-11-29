package com.ikanasinn.stikerin.core.whatsapp.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import com.ikanasinn.stikerin.core.whatsapp.PackChecker
import com.ikanasinn.stikerin.core.whatsapp.PackExportChecker
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppExporter
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppGateway

@Module
@InstallIn(SingletonComponent::class)
internal abstract class WhatsAppModule {
    @Binds
    abstract fun bindGateway(impl: WhatsAppExporter): WhatsAppGateway

    @Binds
    abstract fun bindChecker(impl: PackExportChecker): PackChecker
}
