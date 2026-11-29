package com.ikanasinn.stikerin.core.data.render

import android.graphics.Bitmap
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Rendered square frames kept on disk as raw pixels, so the size fitter's retries read them
 * back instead of decoding and rendering the clip again. One 512 px frame is 1 MB (about
 * 200 MB for 10 s at 20 fps), too much for memory but quick to read. The file lives in the
 * temp directory (the app cache on Android) and is deleted on [close].
 */
internal class RenderedFrameCache private constructor(private val file: File, private val size: Int) : Closeable {
    private val raf = RandomAccessFile(file, "rw")
    private val buffer = ByteBuffer.allocate(size * size * BYTES_PER_PIXEL)

    /** Frames stored so far; [append] adds at this index. */
    var count = 0
        private set

    /** Drops what was stored, e.g. after an interrupted pass. */
    fun clear() {
        count = 0
    }

    /** True when [bitmap] can be stored: a [size]-square ARGB_8888 bitmap. */
    fun fits(bitmap: Bitmap): Boolean =
        bitmap.width == size && bitmap.height == size && bitmap.config == Bitmap.Config.ARGB_8888

    /** Stores [bitmap] as frame [count]. Throws [IOException] when the disk is full. */
    fun append(bitmap: Bitmap) {
        require(fits(bitmap)) { "Frame must be a ${size}px ARGB_8888 square" }
        buffer.clear()
        bitmap.copyPixelsToBuffer(buffer)
        buffer.flip()
        var position = count.toLong() * buffer.capacity()
        while (buffer.hasRemaining()) position += raf.channel.write(buffer, position)
        count++
    }

    /** Frame [index] as a new bitmap. */
    fun read(index: Int): Bitmap {
        require(index in 0 until count) { "Frame $index not stored" }
        buffer.clear()
        var position = index.toLong() * buffer.capacity()
        while (buffer.hasRemaining()) {
            val read = raf.channel.read(buffer, position)
            if (read < 0) throw EOFException("Frame cache truncated")
            position += read
        }
        buffer.flip()
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(buffer) }
    }

    override fun close() {
        runCatching { raf.close() }
        file.delete()
    }

    companion object {
        private const val PREFIX = "frames-"
        private const val BYTES_PER_PIXEL = 4

        /** Files from a process that died mid-encode are removed after this long. */
        private const val STALE_MS = 60 * 60 * 1000L

        /** Free space left for everything else on the device after the cache is full. */
        private const val RESERVE_BYTES = 256L * 1024 * 1024

        /**
         * A new cache in [dir] for [frames] frames, or null when it cannot be created or would
         * leave the disk nearly full (the caller then renders live).
         */
        fun create(
            size: Int,
            frames: Int,
            dir: File = File(System.getProperty("java.io.tmpdir") ?: "."),
        ): RenderedFrameCache? = try {
            dir.mkdirs()
            val cutoff = System.currentTimeMillis() - STALE_MS
            dir.listFiles { f -> f.name.startsWith(PREFIX) && f.lastModified() < cutoff }?.forEach { it.delete() }
            val needed = frames.toLong() * size * size * BYTES_PER_PIXEL
            if (dir.usableSpace < needed + RESERVE_BYTES) null else RenderedFrameCache(File.createTempFile(PREFIX, ".raw", dir), size)
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }
}
