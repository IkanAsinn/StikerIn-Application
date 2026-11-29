package com.ikanasinn.stikerin.core.media

import android.graphics.Bitmap
import java.io.File

/** Frames of an animated GIF, decoded by [GifDecoder]. */
class GifFrameSource(private val bytes: ByteArray) : FrameSource {
    private val info: GifInfo = GifDecoder(bytes).info()

    override val width: Int get() = info.width
    override val height: Int get() = info.height
    override val durationMs: Long get() = info.durationMs

    val frameDurationsMs: List<Int> get() = info.frameDurationsMs

    override fun frames(startMs: Long, endMs: Long, fps: Int, maxSize: Int): List<Bitmap> {
        val times = sampleTimes(startMs, endMs, fps, durationMs)
        val out = ArrayList<Bitmap>(times.size)
        var next = 0
        GifDecoder(bytes).decode { _, frameStart, duration, canvas ->
            val frameEnd = frameStart + duration
            var frame: Bitmap? = null
            while (next < times.size && times[next] < frameEnd) {
                if (times[next] >= frameStart) {
                    frame = frame ?: Bitmap.createBitmap(canvas, width, height, Bitmap.Config.ARGB_8888).scaledToFit(maxSize)
                    out += frame
                }
                next++
            }
            next < times.size
        }
        // Times past the last frame (rounding) repeat it.
        while (out.size < times.size && out.isNotEmpty()) out += out.last()
        return out
    }

    companion object {
        /** Larger files are not plausible sticker sources and would be slow to decode. */
        const val MAX_BYTES = 30L * 1024 * 1024

        fun fromFile(file: File): GifFrameSource {
            if (file.length() > MAX_BYTES) throw GifFormatException("GIF too large")
            return GifFrameSource(file.readBytes())
        }
    }
}
