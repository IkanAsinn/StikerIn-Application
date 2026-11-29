package com.ikanasinn.stikerin.core.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.Closeable
import java.io.IOException

/** Frames of a video file, read with [MediaMetadataRetriever]. Close it when done. */
class VideoFrameSource(path: String) : FrameSource, Closeable {
    private val retriever = MediaMetadataRetriever()

    override val width: Int
    override val height: Int
    override val durationMs: Long

    init {
        try {
            retriever.setDataSource(path)
        } catch (e: RuntimeException) {
            retriever.release()
            throw IOException("Cannot read video", e)
        }
        fun meta(key: Int) = retriever.extractMetadata(key)?.toLongOrNull()
        val rawWidth = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
        val rawHeight = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
        val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
        // Frames come back already rotated, so report the rotated size.
        val swap = rotation == 90 || rotation == 270
        width = if (swap) rawHeight else rawWidth
        height = if (swap) rawWidth else rawHeight
        durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: 0
        if (width <= 0 || height <= 0 || durationMs <= 0) {
            retriever.release()
            throw IOException("Not a video")
        }
    }

    override fun forEachFrame(timesMs: List<Long>, maxSize: Int, action: (index: Int, frame: Bitmap) -> Unit) {
        val (w, h) = fitSize(width, height, maxSize)
        var last: Bitmap? = null
        timesMs.forEachIndexed { index, ms ->
            // CLOSEST decodes the exact frame instead of the nearest key frame.
            val frame = retriever.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
                ?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
                ?: last ?: throw IOException("Cannot read frame at $ms ms")
            last = frame
            action(index, frame)
        }
    }

    override fun close() = retriever.release()
}
