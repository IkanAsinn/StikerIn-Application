package com.ikanasinn.stikerin.core.media

import android.graphics.BitmapFactory
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GifDecoderTest {
    private fun resource(name: String): ByteArray = checkNotNull(javaClass.classLoader!!.getResourceAsStream(name)).readBytes()

    private fun decodeAll(name: String): List<Pair<Int, IntArray>> {
        val frames = mutableListOf<Pair<Int, IntArray>>()
        GifDecoder(resource(name)).decode { _, _, duration, canvas -> frames += duration to canvas.copyOf(); true }
        return frames
    }

    @Test
    fun info_readsSizeAndDelays() {
        val info = GifDecoder(resource("timing.gif")).info()
        assertThat(info.width).isEqualTo(8)
        assertThat(info.height).isEqualTo(8)
        assertThat(info.frameDurationsMs).containsExactly(100, 200, 300).inOrder()
        assertThat(info.durationMs).isEqualTo(600)
    }

    @Test
    fun decode_givesEachFrameItsColourAndStartTime() {
        val starts = mutableListOf<Long>()
        val colours = mutableListOf<Int>()
        GifDecoder(resource("timing.gif")).decode { _, start, _, canvas ->
            starts += start
            colours += canvas[0]
            true
        }
        assertThat(starts).containsExactly(0L, 100L, 300L).inOrder()
        assertThat(colours).containsExactly(Color.RED, Color.GREEN, Color.BLUE).inOrder()
    }

    @Test
    fun decode_canStopEarly() {
        var calls = 0
        GifDecoder(resource("timing.gif")).decode { _, _, _, _ -> calls++; false }
        assertThat(calls).isEqualTo(1)
    }

    @Test
    fun transparency_andDisposeToBackground() {
        val frames = decodeAll("dispose.gif")
        assertThat(frames).hasSize(2)
        val (_, first) = frames[0]
        assertThat(first[1 * 8 + 1]).isEqualTo(Color.BLUE)
        assertThat(Color.alpha(first[1 * 8 + 6])).isEqualTo(0)
        // Frame 0 is disposed to background (transparent) before frame 1 is drawn.
        val (_, second) = frames[1]
        assertThat(Color.alpha(second[1 * 8 + 1])).isEqualTo(0)
        assertThat(second[7 * 8 + 7]).isEqualTo(Color.GREEN)
    }

    @Test
    fun interlacedRows_areInPlace() {
        val (_, canvas) = decodeAll("interlaced.gif").single()
        for (y in 0 until 32) assertThat(Color.red(canvas[y * 32 + 5])).isEqualTo(y * 8)
    }

    @Test
    fun largeNoiseFrame_matchesReferenceDecoder() {
        val (_, canvas) = decodeAll("noise.gif").single()
        val expected = BitmapFactory.decodeByteArray(resource("noise_expected.png"), 0, resource("noise_expected.png").size)
        for (y in 0 until 48) for (x in 0 until 64) {
            assertThat(canvas[y * 64 + x]).isEqualTo(expected.getPixel(x, y))
        }
    }

    @Test
    fun rejectsNonGif_andTruncatedData() {
        assertThrows(GifFormatException::class.java) { GifDecoder(ByteArray(20)).info() }
        val truncated = resource("noise.gif").copyOf(200)
        assertThrows(GifFormatException::class.java) { GifDecoder(truncated).decode { _, _, _, _ -> true } }
    }

    @Test
    fun rejectsScreensAboveTheCap() {
        fun header(width: Int, height: Int) = "GIF89a".toByteArray() + byteArrayOf(
            width.toByte(), (width shr 8).toByte(), height.toByte(), (height shr 8).toByte(), 0, 0, 0,
        ) + byteArrayOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 0x01, 0, 0x3B) // one 1x1 frame
        assertThrows(GifFormatException::class.java) { GifDecoder(header(2049, 2048)).info() }
        assertThat(GifDecoder(header(2048, 2048)).info().width).isEqualTo(2048)
    }

    @Test
    fun shortDelays_areShownAsBrowsersDo() {
        assertThat(GifDecoder.normalizeDelay(0)).isEqualTo(100)
        assertThat(GifDecoder.normalizeDelay(10)).isEqualTo(100)
        assertThat(GifDecoder.normalizeDelay(20)).isEqualTo(20)
    }
}
