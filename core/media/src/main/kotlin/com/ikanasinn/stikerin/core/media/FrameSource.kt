package com.ikanasinn.stikerin.core.media

import android.graphics.Bitmap
import java.io.Closeable
import kotlin.math.roundToInt

/** A GIF or video that frames can be taken from, for trimming, previews and encoding. Close it after use. */
interface FrameSource : Closeable {
    val width: Int
    val height: Int
    val durationMs: Long

    /**
     * Calls [action] with the frame shown at each of [timesMs] (ascending), scaled to fit inside
     * [maxSize] x [maxSize] (aspect ratio kept). Frames are handed over one at a time and not
     * kept, so long clips never need to fit in memory. Equal times may get the same bitmap.
     */
    fun forEachFrame(timesMs: List<Long>, maxSize: Int, action: (index: Int, frame: Bitmap) -> Unit)

    override fun close() {}

    /**
     * Frames shown at [startMs], [startMs] + 1000/[fps], ... while before [endMs]. Returns at
     * least one frame. Keeps them all: for previews, not for full-size encoding.
     */
    fun frames(startMs: Long, endMs: Long, fps: Int, maxSize: Int): List<Bitmap> {
        val out = ArrayList<Bitmap>()
        forEachFrame(sampleTimes(startMs, endMs, fps, durationMs), maxSize) { _, frame -> out += frame }
        return out
    }

    /** The frame shown at [timeMs], scaled to fit inside [maxSize]. */
    fun frameAt(timeMs: Long, maxSize: Int): Bitmap {
        var frame: Bitmap? = null
        forEachFrame(listOf(timeMs.coerceIn(0, maxOf(0, durationMs - 1))), maxSize) { _, f -> frame = f }
        return checkNotNull(frame) { "No frame at $timeMs ms" }
    }

    /** [count] frames spread evenly over the whole source, for a timeline strip. */
    fun thumbnails(count: Int, maxSize: Int): List<Bitmap> {
        require(count > 0) { "count must be positive" }
        val out = ArrayList<Bitmap>(count)
        forEachFrame(List(count) { i -> durationMs * i / count }, maxSize) { _, f -> out += f }
        return out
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
