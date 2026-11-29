package com.ikanasinn.stikerin.core.media

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** A GIF or video that frames can be taken from, for trimming, previews and encoding. */
interface FrameSource {
    val width: Int
    val height: Int
    val durationMs: Long

    /**
     * Frames shown at [startMs], [startMs] + 1000/[fps], ... while before [endMs], each scaled
     * to fit inside [maxSize] x [maxSize] (aspect ratio kept). Returns at least one frame.
     */
    fun frames(startMs: Long, endMs: Long, fps: Int, maxSize: Int): List<Bitmap>

    /** The frame shown at [timeMs], scaled to fit inside [maxSize]. */
    fun frameAt(timeMs: Long, maxSize: Int): Bitmap = frames(timeMs, timeMs + 1, 1000, maxSize).first()

    /** [count] frames spread evenly over the whole source, for a timeline strip. */
    fun thumbnails(count: Int, maxSize: Int): List<Bitmap> {
        require(count > 0) { "count must be positive" }
        return List(count) { i -> frameAt(durationMs * i / count, maxSize) }
    }
}

/** Sample times for [fps] in [startMs, endMs): at least one, never past the source's end. */
fun sampleTimes(startMs: Long, endMs: Long, fps: Int, durationMs: Long): List<Long> {
    require(fps > 0) { "fps must be positive" }
    val start = startMs.coerceIn(0, maxOf(0, durationMs - 1))
    val end = endMs.coerceIn(start + 1, maxOf(start + 1, durationMs))
    val count = maxOf(1, ((end - start) * fps / 1000.0).roundToInt())
    return List(count) { i -> start + (i * 1000.0 / fps).roundToInt() }.filter { it < end }.ifEmpty { listOf(start) }
}

/** Size that fits [width] x [height] inside [maxSize] x [maxSize]; never upscales. */
internal fun fitSize(width: Int, height: Int, maxSize: Int): Pair<Int, Int> {
    val scale = minOf(1f, maxSize.toFloat() / maxOf(width, height))
    return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
}

internal fun Bitmap.scaledToFit(maxSize: Int): Bitmap {
    val (w, h) = fitSize(width, height, maxSize)
    return if (w == width && h == height) this else Bitmap.createScaledBitmap(this, w, h, true)
}
