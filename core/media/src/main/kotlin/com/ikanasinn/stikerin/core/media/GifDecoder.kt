package com.ikanasinn.stikerin.core.media

import java.io.IOException

/** Thrown for data that is not a GIF this decoder can read. */
class GifFormatException(message: String) : IOException(message)

/** Size and timing of a GIF, read without decoding pixels. */
data class GifInfo(val width: Int, val height: Int, val frameDurationsMs: List<Int>) {
    val frameCount: Int get() = frameDurationsMs.size
    val durationMs: Long get() = frameDurationsMs.sumOf { it.toLong() }
}

/**
 * A small GIF87a/89a decoder: LZW, global and local palettes, transparency, interlacing and the
 * three disposal methods. Frames are composed onto a canvas like a browser shows them.
 *
 * [ImageDecoder]/[AnimatedImageDrawable][android.graphics.drawable.AnimatedImageDrawable] cannot
 * seek to a frame or report per-frame delays, which trimming and encoding need.
 */
class GifDecoder(private val data: ByteArray) {
    private var pos = 0

    /** Reads the size and the frame delays only. */
    fun info(): GifInfo {
        val header = readHeader()
        val durations = mutableListOf<Int>()
        var delay = 0
        walk(
            onControl = { control -> delay = control.delayMs },
            onImage = {
                skipImage()
                durations += delay
                delay = 0
                true
            },
        )
        if (durations.isEmpty()) throw GifFormatException("GIF has no frames")
        return GifInfo(header.width, header.height, durations.map(::normalizeDelay))
    }

    /**
     * Decodes every frame. [onFrame] gets the frame index, its start time, its duration and the
     * composed canvas (ARGB, [GifInfo.width] x [GifInfo.height], reused between calls: copy what
     * you keep). Return false to stop early.
     */
    fun decode(onFrame: (index: Int, startMs: Long, durationMs: Int, canvas: IntArray) -> Boolean) {
        val header = readHeader()
        val width = header.width
        val height = header.height
        val canvas = IntArray(width * height)
        var previous: IntArray? = null
        var control = GraphicControl()
        var index = 0
        var time = 0L
        walk(
            onControl = { control = it },
            onImage = {
                val descriptor = readImageDescriptor()
                val palette = descriptor.localPalette ?: header.globalPalette
                    ?: throw GifFormatException("Frame has no palette")
                if (control.disposal == DISPOSE_PREVIOUS) previous = canvas.copyOf()
                val indices = decodeLzw(descriptor.width * descriptor.height)
                draw(canvas, width, height, descriptor, palette, indices, control.transparentIndex)
                val duration = normalizeDelay(control.delayMs)
                if (!onFrame(index, time, duration, canvas)) return@walk false
                when (control.disposal) {
                    DISPOSE_BACKGROUND -> clear(canvas, width, height, descriptor)
                    DISPOSE_PREVIOUS -> previous?.copyInto(canvas)
                }
                previous = null
                time += duration
                index++
                control = GraphicControl()
                true
            },
        )
    }

    private class Header(val width: Int, val height: Int, val globalPalette: IntArray?)

    private class GraphicControl(val disposal: Int = 0, val delayMs: Int = 0, val transparentIndex: Int = -1)

    private class ImageDescriptor(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int,
        val interlaced: Boolean,
        val localPalette: IntArray?,
    )

    private fun readHeader(): Header {
        pos = 0
        if (data.size < 13) throw GifFormatException("Too short for a GIF")
        val signature = String(data, 0, 6, Charsets.US_ASCII)
        if (signature != "GIF87a" && signature != "GIF89a") throw GifFormatException("Not a GIF")
        pos = 6
        val width = readShort()
        val height = readShort()
        val flags = readByte()
        pos += 2 // background colour index, pixel aspect ratio
        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_PIXELS) {
            throw GifFormatException("Unsupported GIF size ${width}x$height")
        }
        val palette = if (flags and 0x80 != 0) readPalette(1 shl ((flags and 0x07) + 1)) else null
        return Header(width, height, palette)
    }

    /** Walks the blocks after the header. [onImage] must consume the image; false stops. */
    private inline fun walk(onControl: (GraphicControl) -> Unit, onImage: () -> Boolean) {
        while (pos < data.size) {
            when (readByte()) {
                0x21 -> {
                    val label = readByte()
                    if (label == 0xF9) onControl(readGraphicControl()) else skipSubBlocks()
                }
                0x2C -> if (!onImage()) return
                0x3B -> return
                // Trailing garbage after the last frame is common; stop rather than fail.
                else -> return
            }
        }
    }

    private fun readGraphicControl(): GraphicControl {
        val size = readByte()
        if (size < 4) throw GifFormatException("Bad graphic control block")
        val flags = readByte()
        val delay = readShort() * 10
        val transparent = readByte()
        pos += size - 4
        skipSubBlocks()
        return GraphicControl(
            disposal = (flags shr 2) and 0x07,
            delayMs = delay,
            transparentIndex = if (flags and 0x01 != 0) transparent else -1,
        )
    }

    private fun readImageDescriptor(): ImageDescriptor {
        val left = readShort()
        val top = readShort()
        val width = readShort()
        val height = readShort()
        val flags = readByte()
        if (width.toLong() * height > MAX_PIXELS) throw GifFormatException("Frame too large")
        val palette = if (flags and 0x80 != 0) readPalette(1 shl ((flags and 0x07) + 1)) else null
        return ImageDescriptor(left, top, width, height, interlaced = flags and 0x40 != 0, localPalette = palette)
    }

    private fun skipImage() {
        readImageDescriptor()
        pos++ // LZW minimum code size
        skipSubBlocks()
    }

    /** Decodes the LZW image data that follows an image descriptor into palette indices. */
    private fun decodeLzw(pixelCount: Int): ByteArray {
        val minCodeSize = readByte()
        if (minCodeSize !in 1..11) throw GifFormatException("Bad LZW code size $minCodeSize")
        val out = ByteArray(pixelCount)
        val clear = 1 shl minCodeSize
        val end = clear + 1
        val prefix = ShortArray(MAX_CODES)
        val suffix = ByteArray(MAX_CODES)
        val first = ByteArray(MAX_CODES)
        val stack = ByteArray(MAX_CODES + 1)
        for (i in 0 until clear) {
            suffix[i] = i.toByte()
            first[i] = i.toByte()
        }
        var codeSize = minCodeSize + 1
        var next = end + 1
        var old = -1
        var written = 0

        var bits = 0
        var bitCount = 0
        var blockLeft = 0
        var finished = false

        while (!finished && written < pixelCount) {
            // Fill the bit buffer from the sub-blocks.
            while (bitCount < codeSize) {
                if (blockLeft == 0) {
                    blockLeft = readByte()
                    if (blockLeft == 0) {
                        finished = true
                        break
                    }
                }
                bits = bits or (readByte() shl bitCount)
                bitCount += 8
                blockLeft--
            }
            if (finished) break
            val code = bits and ((1 shl codeSize) - 1)
            bits = bits ushr codeSize
            bitCount -= codeSize

            if (code == clear) {
                codeSize = minCodeSize + 1
                next = end + 1
                old = -1
                continue
            }
            if (code == end) break
            if (old == -1) {
                if (code >= clear) throw GifFormatException("Bad first LZW code")
                out[written++] = suffix[code]
                old = code
                continue
            }
            var top = 0
            var current = code
            if (code >= next) {
                if (code > next) throw GifFormatException("Bad LZW code")
                stack[top++] = first[old]
                current = old
            }
            while (current >= clear) {
                stack[top++] = suffix[current]
                current = prefix[current].toInt()
            }
            stack[top++] = suffix[current]
            if (next < MAX_CODES) {
                prefix[next] = old.toShort()
                // The new string is the previous one plus the first byte of the current one.
                suffix[next] = suffix[current]
                first[next] = first[old]
                next++
                if (next == (1 shl codeSize) && codeSize < MAX_CODE_SIZE) codeSize++
            }
            while (top > 0 && written < pixelCount) out[written++] = stack[--top]
            old = code
        }
        // Skip what is left of this image's data (including the terminator).
        if (!finished) {
            pos += blockLeft
            skipSubBlocks()
        }
        return out
    }

    private fun draw(
        canvas: IntArray,
        width: Int,
        height: Int,
        d: ImageDescriptor,
        palette: IntArray,
        indices: ByteArray,
        transparent: Int,
    ) {
        for (row in 0 until d.height) {
            val y = d.top + if (d.interlaced) interlacedRow(row, d.height) else row
            if (y !in 0 until height) continue
            for (col in 0 until d.width) {
                val x = d.left + col
                if (x !in 0 until width) continue
                val index = indices[row * d.width + col].toInt() and 0xFF
                if (index == transparent || index >= palette.size) continue
                canvas[y * width + x] = palette[index]
            }
        }
    }

    private fun clear(canvas: IntArray, width: Int, height: Int, d: ImageDescriptor) {
        for (y in maxOf(0, d.top) until minOf(height, d.top + d.height)) {
            canvas.fill(0, y * width + maxOf(0, d.left), y * width + minOf(width, d.left + d.width))
        }
    }

    /** Maps the n-th stored row of an interlaced image to its real row. */
    private fun interlacedRow(n: Int, height: Int): Int {
        val pass1 = (height + 7) / 8
        val pass2 = (height + 3) / 8
        val pass3 = (height + 1) / 4
        return when {
            n < pass1 -> n * 8
            n < pass1 + pass2 -> (n - pass1) * 8 + 4
            n < pass1 + pass2 + pass3 -> (n - pass1 - pass2) * 4 + 2
            else -> (n - pass1 - pass2 - pass3) * 2 + 1
        }
    }

    private fun readPalette(size: Int): IntArray {
        if (pos + size * 3 > data.size) throw GifFormatException("Truncated palette")
        return IntArray(size) {
            val r = data[pos++].toInt() and 0xFF
            val g = data[pos++].toInt() and 0xFF
            val b = data[pos++].toInt() and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun skipSubBlocks() {
        while (pos < data.size) {
            val size = readByte()
            if (size == 0) return
            pos += size
        }
    }

    private fun readByte(): Int {
        if (pos >= data.size) throw GifFormatException("Truncated GIF")
        return data[pos++].toInt() and 0xFF
    }

    private fun readShort(): Int = readByte() or (readByte() shl 8)

    companion object {
        private const val MAX_CODES = 4096
        private const val MAX_CODE_SIZE = 12
        private const val DISPOSE_BACKGROUND = 2
        private const val DISPOSE_PREVIOUS = 3

        /**
         * 2048 x 2048: an open GIF holds the canvas, a copy for disposal, the index buffer and
         * a frame bitmap (about 50 MB at this size). Larger is not a sticker source.
         */
        const val MAX_PIXELS = 2048L * 2048L

        /** Browsers show delays of 0–10 ms as 100 ms; GIFs made for the web rely on it. */
        fun normalizeDelay(delayMs: Int): Int = if (delayMs <= 10) 100 else delayMs
    }
}
