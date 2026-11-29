package com.ikanasinn.stikerin.core.whatsapp

import com.google.common.truth.Truth.assertThat
import org.junit.Test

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
}
