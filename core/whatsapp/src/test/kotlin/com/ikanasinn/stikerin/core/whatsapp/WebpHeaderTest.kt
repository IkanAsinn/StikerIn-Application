package com.ikanasinn.stikerin.core.whatsapp

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WebpHeaderTest {
    private fun header(chunk: String, flags: Int): ByteArray {
        val bytes = ByteArray(30)
        "RIFF".toByteArray().copyInto(bytes, 0)
        "WEBP".toByteArray().copyInto(bytes, 8)
        chunk.toByteArray().copyInto(bytes, 12)
        bytes[20] = flags.toByte()
        return bytes
    }

    @Test
    fun animationFlag_isDetected() {
        assertThat(WebpHeader.isAnimated(header("VP8X", 0x02))).isTrue()
        assertThat(WebpHeader.isAnimated(header("VP8X", 0x10))).isFalse()
        assertThat(WebpHeader.isAnimated(header("VP8 ", 0x02))).isFalse()
        assertThat(WebpHeader.isAnimated(ByteArray(4))).isFalse()
    }

    @get:Rule
    val temp = TemporaryFolder()

    /** Made by the native encoder test: 64x64, frames of 50, 100 and 150 ms. */
    private fun fixture(): ByteArray = checkNotNull(javaClass.getResourceAsStream("/anim_3frames.webp")).readBytes()

    private fun file(bytes: ByteArray): File = temp.newFile().apply { writeBytes(bytes) }

    @Test
    fun readAnimation_readsCanvasAndFrameDurations() {
        val animation = WebpHeader.readAnimation(file(fixture()))!!
        assertThat(animation.width).isEqualTo(64)
        assertThat(animation.height).isEqualTo(64)
        assertThat(animation.frameDurationsMs).containsExactly(50, 100, 150).inOrder()
    }

    @Test
    fun readAnimation_stillOrBrokenFiles_returnNull() {
        assertThat(WebpHeader.readAnimation(file(header("VP8 ", 0)))).isNull()
        assertThat(WebpHeader.readAnimation(file(ByteArray(3)))).isNull()
        assertThat(WebpHeader.readAnimation(file(fixture().copyOf(40)))).isNull()
    }
}
