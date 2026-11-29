package com.ikanasinn.stikerin.core.webp

import android.graphics.Bitmap
import javax.inject.Inject

/** A frame of an animation and how long it is shown. */
class AnimationFrame(val bitmap: Bitmap, val durationMs: Int)

/** Encodes animated stickers. */
interface AnimatedStickerEncoder {
    /**
     * Encodes 512x512 [frames] (sampled at [sourceFps]) as an animated WebP no larger than
     * [maxBytes], dropping quality, fps and finally frames as needed ([AnimatedSizeFitter]).
     */
    fun encode(
        frames: List<Bitmap>,
        sourceFps: Int,
        maxBytes: Int = StickerSpec.ANIMATED_MAX_BYTES,
    ): AnimatedFitResult

    /** One encode at a fixed quality, for quick size estimates. */
    fun encodeOnce(frames: List<AnimationFrame>, quality: Int): ByteArray
}

/** Animated WebP through libwebp's WebPAnimEncoder (JNI, see src/main/cpp). */
class NativeAnimatedWebpEncoder @Inject constructor() : AnimatedStickerEncoder {
    override fun encode(frames: List<Bitmap>, sourceFps: Int, maxBytes: Int): AnimatedFitResult {
        require(frames.isNotEmpty()) { "No frames" }
        val squares = frames.map { it.toSquare(StickerSpec.STICKER_SIZE_PX) }
        return AnimatedSizeFitter.fit(squares.size, sourceFps, maxBytes) { plan, quality ->
            encodeOnce(plan.indices.zip(plan.durationsMs) { i, ms -> AnimationFrame(squares[i], ms) }, quality)
        }
    }

    override fun encodeOnce(frames: List<AnimationFrame>, quality: Int): ByteArray {
        require(frames.isNotEmpty()) { "No frames" }
        loadLibrary()
        val bitmaps = frames.map { it.bitmap.asArgb8888() }.toTypedArray()
        val durations = IntArray(frames.size) { frames[it].durationMs }
        return checkNotNull(nativeEncode(bitmaps, durations, quality.toFloat(), METHOD)) {
            "Animated WebP encoding failed"
        }
    }

    private fun Bitmap.asArgb8888(): Bitmap =
        if (config == Bitmap.Config.ARGB_8888) this else copy(Bitmap.Config.ARGB_8888, false)

    companion object {
        /** libwebp's speed/size trade-off: 4 is its default, a good balance on phones. */
        private const val METHOD = 4

        @Volatile
        private var loaded = false

        private fun loadLibrary() {
            if (!loaded) {
                System.loadLibrary("stikerin_webp")
                loaded = true
            }
        }

        @JvmStatic
        private external fun nativeEncode(
            frames: Array<Bitmap>,
            durationsMs: IntArray,
            quality: Float,
            method: Int,
        ): ByteArray?
    }
}
