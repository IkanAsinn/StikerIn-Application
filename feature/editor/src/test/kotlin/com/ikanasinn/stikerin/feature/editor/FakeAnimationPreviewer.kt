package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.feature.editor.animation.AnimationPreviewer

/** A 6-second clip; the estimate is 10 KB per sampled frame. */
class FakeAnimationPreviewer(var durationMs: Long = 6_000) : AnimationPreviewer {
    val estimates = mutableListOf<StickerSource.Animated>()
    val frameRequests = mutableListOf<StickerSource.Animated>()

    override fun durationMs(source: StickerSource.Animated): Long = durationMs

    override fun thumbnails(source: StickerSource.Animated, count: Int): List<Bitmap> =
        List(count) { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888) }

    override fun frames(source: StickerSource.Animated, maxFrames: Int): List<Bitmap> {
        frameRequests += source
        return List(3) { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) }
    }

    override suspend fun estimateBytes(
        source: StickerSource.Animated,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): Int {
        estimates += source
        return (source.trimDurationMs * source.fps / 1000).toInt() * 10_000
    }
}
