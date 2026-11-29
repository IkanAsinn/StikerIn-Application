package com.ikanasinn.stikerin.core.whatsapp

import android.graphics.BitmapFactory
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject

/** Reads size and dimensions of a sticker or tray file without decoding pixels. */
class ImageInfoReader @Inject constructor() {
    fun read(file: File): ImageInfo? {
        if (!file.isFile) return null
        WebpHeader.readAnimation(file)?.let { animation ->
            return ImageInfo(
                sizeBytes = file.length(),
                width = animation.width,
                height = animation.height,
                frameCount = animation.frameDurationsMs.size,
                frameDurationsMs = animation.frameDurationsMs,
            )
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        return ImageInfo(sizeBytes = file.length(), width = options.outWidth, height = options.outHeight)
    }
}

/** Minimal RIFF/WebP header parsing. */
internal object WebpHeader {
    /** True if the file is an extended WebP (VP8X) with the animation flag set. */
    fun isAnimated(file: File): Boolean {
        val header = ByteArray(21)
        val read = file.inputStream().use { it.read(header) }
        return isAnimated(header.copyOf(read.coerceAtLeast(0)))
    }

    fun isAnimated(header: ByteArray): Boolean {
        if (header.size < 21) return false
        val riff = String(header, 0, 4, Charsets.US_ASCII)
        val webp = String(header, 8, 4, Charsets.US_ASCII)
        val chunk = String(header, 12, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || webp != "WEBP" || chunk != "VP8X") return false
        return header[20].toInt() and ANIMATION_FLAG != 0
    }

    /** Canvas size and frame durations of an animated WebP. */
    class Animation(val width: Int, val height: Int, val frameDurationsMs: List<Int>)

    /**
     * Walks the RIFF chunks of [file] (without decoding pixels) and returns its animation, or
     * null when it is not an animated WebP or is malformed.
     */
    fun readAnimation(file: File): Animation? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(12)
            raf.readFully(head)
            if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WEBP") {
                return@use null
            }
            val end = minOf(raf.length(), 8L + le32(head, 4))
            var pos = 12L
            var width = 0
            var height = 0
            var animated = false
            val durations = ArrayList<Int>()
            val chunk = ByteArray(16)
            while (pos + 8 <= end) {
                raf.seek(pos)
                raf.readFully(chunk, 0, 8)
                val fourcc = String(chunk, 0, 4, Charsets.US_ASCII)
                val size = le32(chunk, 4)
                when (fourcc) {
                    "VP8X" -> {
                        raf.readFully(chunk, 0, 10)
                        animated = chunk[0].toInt() and ANIMATION_FLAG != 0
                        width = le24(chunk, 4) + 1
                        height = le24(chunk, 7) + 1
                    }
                    // x, y, width-1, height-1 (3 bytes each), then the 3-byte duration.
                    "ANMF" -> {
                        raf.readFully(chunk, 0, 15)
                        durations += le24(chunk, 12)
                    }
                }
                pos += 8 + size + (size and 1)
            }
            if (animated && width > 0 && height > 0 && durations.isNotEmpty()) Animation(width, height, durations) else null
        }
    }.getOrNull()

    private fun le24(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or ((b[at + 2].toInt() and 0xFF) shl 16)

    private fun le32(b: ByteArray, at: Int): Long = (le24(b, at).toLong()) or ((b[at + 3].toLong() and 0xFF) shl 24)

    private const val ANIMATION_FLAG = 0x02
}
