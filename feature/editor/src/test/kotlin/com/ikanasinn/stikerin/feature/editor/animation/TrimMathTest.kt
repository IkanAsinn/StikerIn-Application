package com.ikanasinn.stikerin.feature.editor.animation

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrimMathTest {
    @Test
    fun validRange_isKept() {
        assertThat(TrimMath.adjust(1_000, 3_000, previousStart = 0, durationMs = 6_000)).isEqualTo(1_000L to 3_000L)
    }

    @Test
    fun movingEndPastTenSeconds_dragsStartAlong() {
        assertThat(TrimMath.adjust(0, 12_000, previousStart = 0, durationMs = 20_000)).isEqualTo(2_000L to 12_000L)
    }

    @Test
    fun movingStartTooFarBack_dragsEndAlong() {
        assertThat(TrimMath.adjust(1_000, 15_000, previousStart = 5_000, durationMs = 20_000)).isEqualTo(1_000L to 11_000L)
    }

    @Test
    fun handlesNeverGetCloserThanMinimum() {
        assertThat(TrimMath.adjust(2_950, 3_000, previousStart = 1_000, durationMs = 6_000)).isEqualTo(2_950L to 3_150L)
        assertThat(TrimMath.adjust(1_000, 1_050, previousStart = 1_000, durationMs = 6_000)).isEqualTo(850L to 1_050L)
    }

    @Test
    fun rangeStaysInsideTheSource() {
        assertThat(TrimMath.adjust(-500, 7_000, previousStart = 0, durationMs = 6_000)).isEqualTo(0L to 6_000L)
        assertThat(TrimMath.adjust(5_990, 6_000, previousStart = 0, durationMs = 6_000)).isEqualTo(5_800L to 6_000L)
    }

    @Test
    fun sourceShorterThanMinimum_usesAllOfIt() {
        assertThat(TrimMath.adjust(0, 150, previousStart = 0, durationMs = 150)).isEqualTo(0L to 150L)
    }
}
