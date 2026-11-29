package com.ikanasinn.stikerin.core.webp

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AnimatedSizeFitterTest {
    /** Fake encoder: each frame costs quality * 100 bytes. */
    private class Fake {
        val tries = mutableListOf<Pair<Int, Int>>() // frames to quality
        fun encode(plan: FramePlan, quality: Int): ByteArray {
            tries += plan.indices.size to quality
            return ByteArray(plan.indices.size * quality * 100)
        }
    }

    @Test
    fun plan_halvesFramesAndKeepsTotalDuration() {
        val plan = AnimatedSizeFitter.plan(frameCount = 40, sourceFps = 20, fps = 10, lengthMs = 2_000)
        assertThat(plan.indices).hasSize(20)
        assertThat(plan.indices.take(3)).containsExactly(0, 2, 4).inOrder()
        assertThat(plan.durationMs).isEqualTo(2_000)
        assertThat(plan.durationsMs.toSet()).containsExactly(100)
    }

    @Test
    fun plan_15fps_hasNoDrift() {
        val plan = AnimatedSizeFitter.plan(frameCount = 60, sourceFps = 20, fps = 15, lengthMs = 3_000)
        assertThat(plan.indices).hasSize(45)
        // 1000 / 15 is not whole: durations alternate 67/66 but add up exactly.
        assertThat(plan.durationMs).isEqualTo(3_000)
        assertThat(plan.indices.last()).isAtMost(59)
        assertThat(plan.durationsMs.all { it >= AnimatedSizeFitter.MIN_FRAME_MS }).isTrue()
    }

    @Test
    fun fitsAtFirstStep_whenSmall() {
        val fake = Fake()
        val result = AnimatedSizeFitter.fit(frameCount = 20, sourceFps = 20, maxBytes = 1_000_000, encode = fake::encode)
        result as AnimatedFitResult.Success
        assertThat(result.quality).isEqualTo(75)
        assertThat(result.fps).isEqualTo(20)
        assertThat(result.durationMs).isEqualTo(1_000)
        assertThat(fake.tries).hasSize(1)
    }

    @Test
    fun lowersQualityFirst_thenFps() {
        val fake = Fake()
        // 40 frames at 20 fps: quality 20 gives 80_000 bytes. Limit 70_000 needs 15 fps (30 frames).
        val result = AnimatedSizeFitter.fit(frameCount = 40, sourceFps = 20, maxBytes = 70_000, encode = fake::encode)
        result as AnimatedFitResult.Success
        assertThat(result.fps).isEqualTo(15)
        assertThat(result.frameCount).isEqualTo(30)
        assertThat(result.durationMs).isEqualTo(2_000)
        // All qualities were tried at 20 fps; at 15 fps the predicted sizes skip straight to the fitting one.
        assertThat(fake.tries.take(5).map { it.second }).containsExactly(75, 60, 45, 30, 20).inOrder()
        assertThat(fake.tries.drop(5)).containsExactly(30 to 20)
        assertThat(result.quality).isEqualTo(20)
    }

    @Test
    fun startsAtChosenFps_belowTwenty() {
        val fake = Fake()
        AnimatedSizeFitter.fit(frameCount = 10, sourceFps = 10, maxBytes = 1_000_000, encode = fake::encode)
        assertThat(fake.tries).containsExactly(10 to 75)
    }

    @Test
    fun shortensClip_whenLowestFpsStillTooLarge() {
        val fake = Fake()
        // 100 frames at 20 fps (5 s). At 10 fps, quality 20: 50 frames = 100_000 bytes.
        val result = AnimatedSizeFitter.fit(frameCount = 100, sourceFps = 20, maxBytes = 60_000, encode = fake::encode)
        result as AnimatedFitResult.Success
        assertThat(result.fps).isEqualTo(10)
        assertThat(result.durationMs).isEqualTo(2_500)
        assertThat(result.frameCount).isEqualTo(25)
    }

    @Test
    fun tooLarge_reportsSmallestSize() {
        val result = AnimatedSizeFitter.fit(frameCount = 100, sourceFps = 20, maxBytes = 1_000) { plan, q ->
            ByteArray(plan.indices.size * q * 100)
        }
        assertThat(result).isEqualTo(AnimatedFitResult.TooLarge(smallestSize = 25 * 20 * 100, limitBytes = 1_000))
    }
}
