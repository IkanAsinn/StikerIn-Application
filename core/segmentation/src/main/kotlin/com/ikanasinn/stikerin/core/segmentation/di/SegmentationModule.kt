package com.ikanasinn.stikerin.core.segmentation.di

import com.ikanasinn.stikerin.core.segmentation.MlKitSubjectSegmenter
import com.ikanasinn.stikerin.core.segmentation.SubjectSegmenterGateway
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class SegmentationModule {
    @Binds
    abstract fun bindSegmenter(impl: MlKitSubjectSegmenter): SubjectSegmenterGateway
}
