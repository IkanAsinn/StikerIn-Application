package com.ikanasinn.stikerin.core.webp

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SizeFitterTest {
    /** Fake encoder: output size grows with quality. */
    private fun sizeFor(quality: Int) = quality * 1_000

    @Test
    fun returnsHighestQualityThatFits() {
        val tried = mutableListOf<Int>()
        val result = SizeFitter.fitStatic(maxBytes = 72_000) { q -> tried += q; ByteArray(sizeFor(q)) }
        assertThat(result).isInstanceOf(FitResult.Success::class.java)
        result as FitResult.Success
        assertThat(result.quality).isEqualTo(70)
        assertThat(result.bytes.size).isEqualTo(70_000)
        // Steps down one at a time from the best quality and stops at the first fit.
        assertThat(tried).containsExactly(95, 90, 85, 80, 75, 70).inOrder()
    }

    @Test
    fun firstStepFits_encodesOnce() {
        var calls = 0
        val result = SizeFitter.fitStatic(maxBytes = 1_000_000) { calls++; ByteArray(10) }
        assertThat(calls).isEqualTo(1)
        assertThat((result as FitResult.Success).quality).isEqualTo(95)
    }

    @Test
    fun exactLimit_fits() {
        val result = SizeFitter.fitStatic(maxBytes = 50_000, qualitySteps = listOf(50)) { ByteArray(50_000) }
        assertThat(result).isInstanceOf(FitResult.Success::class.java)
    }

    @Test
    fun nothingFits_returnsTooLargeWithSmallestSize() {
        val result = SizeFitter.fitStatic(maxBytes = 1_000) { q -> ByteArray(sizeFor(q)) }
        assertThat(result).isEqualTo(FitResult.TooLarge(smallestSize = 5_000, limitBytes = 1_000))
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptySteps_throws() {
        SizeFitter.fitStatic(maxBytes = 10, qualitySteps = emptyList()) { ByteArray(1) }
    }
}
