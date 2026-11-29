package com.ikanasinn.stikerin.core.webp

import android.graphics.Bitmap
import javax.inject.Inject

/**
 * Delivers frames on demand: called with increasing frame indices, it must pass each frame to
 * `sink` in that order. Frames are not kept, so callers can render them one at a time instead
 * of holding the whole animation in memory (200 frames at 512 px are about 200 MB).
 */
fun interface FrameStream {
    fun frames(indices: List<Int>, sink: (Bitmap) -> Unit)
}

/** Encodes animated stickers. */
interface AnimatedStickerEncoder {
    /**
     * Encodes [frameCount] frames sampled at [sourceFps] as an animated 512x512 WebP no larger
     * than [maxBytes], lowering quality, fps and finally length as needed ([AnimatedSizeFitter]).
     */
    fun encode(
        frameCount: Int,
        sourceFps: Int,
        frames: FrameStream,
        maxBytes: Int = StickerSpec.ANIMATED_MAX_BYTES,
    ): AnimatedFitResult

    /** One encode of [plan] at a fixed quality, e.g. for a size estimate. */
    fun encodeOnce(plan: FramePlan, quality: Int, frames: FrameStream): ByteArray
}

/** Animated WebP through libwebp's WebPAnimEncoder (JNI, see src/main/cpp). */
class NativeAnimatedWebpEncoder @Inject constructor() : AnimatedStickerEncoder {
    override fun encode(frameCount: Int, sourceFps: Int, frames: FrameStream, maxBytes: Int): AnimatedFitResult =
        AnimatedSizeFitter.fit(frameCount, sourceFps, maxBytes) { plan, quality -> encodeOnce(plan, quality, frames) }

    override fun encodeOnce(plan: FramePlan, quality: Int, frames: FrameStream): ByteArray {
        require(plan.indices.isNotEmpty()) { "No frames" }
        loadLibrary()
        val size = StickerSpec.STICKER_SIZE_PX
        val handle = nativeCreate(size, size, quality.toFloat(), METHOD)
        check(handle != 0L) { "Cannot start the animated WebP encoder" }
        try {
            var index = 0
            frames.frames(plan.indices) { bitmap ->
                check(index < plan.durationsMs.size) { "Too many frames" }
                val square = bitmap.toSquare(size)
                check(nativeAdd(handle, square, plan.durationsMs[index])) { "Cannot add frame $index" }
                index++
            }
            check(index == plan.indices.size) { "Expected ${plan.indices.size} frames, got $index" }
            return checkNotNull(nativeFinish(handle)) { "Animated WebP encoding failed" }
        } finally {
            nativeRelease(handle)
        }
    }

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

        @JvmStatic private external fun nativeCreate(width: Int, height: Int, quality: Float, method: Int): Long

        @JvmStatic private external fun nativeAdd(handle: Long, bitmap: Bitmap, durationMs: Int): Boolean

        @JvmStatic private external fun nativeFinish(handle: Long): ByteArray?

        @JvmStatic private external fun nativeRelease(handle: Long)
    }
}
