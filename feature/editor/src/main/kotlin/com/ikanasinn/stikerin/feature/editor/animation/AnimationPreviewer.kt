package com.ikanasinn.stikerin.feature.editor.animation

import android.graphics.Bitmap
import com.ikanasinn.stikerin.core.data.render.AnimatedStickerRenderer
import com.ikanasinn.stikerin.core.data.render.FrameSourceFactory
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.media.sampleTimes
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.StickerSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

/** Frames and size estimates for the Animasi tab. Blocking: call off the main thread. */
interface AnimationPreviewer {
    /** Length of the whole source. */
    fun durationMs(source: StickerSource.Animated): Long

    /** [count] cropped frames spread over the whole source, for the trim strip. */
    fun thumbnails(source: StickerSource.Animated, count: Int): List<Bitmap>

    /**
     * Cropped frames of the trimmed clip at its fps, for playback on the canvas (layers are
     * drawn on top live). At most [maxFrames]: longer clips are sampled more sparsely.
     */
    fun frames(source: StickerSource.Animated, maxFrames: Int): List<Bitmap>

    /** Expected WebP size in bytes before any size fitting. Stops when the caller is cancelled. */
    suspend fun estimateBytes(
        source: StickerSource.Animated,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): Int
}

class DefaultAnimationPreviewer @Inject constructor(
    private val sources: FrameSourceFactory,
    private val renderer: AnimatedStickerRenderer,
) : AnimationPreviewer {
    override fun durationMs(source: StickerSource.Animated): Long = renderer.durationMs(source)

    override fun thumbnails(source: StickerSource.Animated, count: Int): List<Bitmap> = sources.open(source).use { frames ->
        frames.thumbnails(count, THUMBNAIL_DECODE).map { AnimatedStickerRenderer.crop(it, source.crop, THUMBNAIL_SIZE) }
    }

    override fun frames(source: StickerSource.Animated, maxFrames: Int): List<Bitmap> = sources.open(source).use { frames ->
        val times = sampleTimes(source.trimStartMs, source.trimEndMs, source.fps, frames.durationMs)
        val step = (times.size + maxFrames - 1) / maxFrames
        val picked = times.filterIndexed { i, _ -> i % step == 0 }
        val out = ArrayList<Bitmap>(picked.size)
        frames.forEachFrame(picked, PLAYBACK_DECODE) { _, frame -> out += AnimatedStickerRenderer.crop(frame, source.crop, PLAYBACK_SIZE) }
        out
    }

    override suspend fun estimateBytes(
        source: StickerSource.Animated,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): Int = renderer.estimateBytes(source, layers, images, effect)

    companion object {
        private const val THUMBNAIL_SIZE = 96
        private const val THUMBNAIL_DECODE = 192
        private const val PLAYBACK_SIZE = 320
        private const val PLAYBACK_DECODE = 640
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class AnimationModule {
    @Binds
    abstract fun bindAnimationPreviewer(impl: DefaultAnimationPreviewer): AnimationPreviewer
}
