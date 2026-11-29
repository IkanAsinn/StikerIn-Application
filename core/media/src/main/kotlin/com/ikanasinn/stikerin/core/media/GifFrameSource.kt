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

    override fun forEachFrame(timesMs: List<Long>, maxSize: Int, action: (index: Int, frame: Bitmap) -> Unit) {
        if (timesMs.isEmpty()) return
        var next = 0
        var last: Bitmap? = null
        GifDecoder(bytes).decode { _, frameStart, duration, canvas ->
            val frameEnd = frameStart + duration
            var frame: Bitmap? = null
            while (next < timesMs.size && timesMs[next] < frameEnd) {
                frame = frame ?: Bitmap.createBitmap(canvas, width, height, Bitmap.Config.ARGB_8888).scaledToFit(maxSize)
                action(next, frame)
                next++
            }
            if (frame != null) last = frame
            next < timesMs.size
        }
        // Times past the end (rounding) repeat the last frame shown.
        val tail = last ?: return
        while (next < timesMs.size) action(next++, tail)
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
