package com.ikanasinn.stikerin.core.webp

import kotlin.math.roundToInt

/** Frame timing of an animation: display time of each frame in milliseconds. */
data class FramePlan(val indices: List<Int>, val durationsMs: List<Int>) {
    val durationMs: Int get() = durationsMs.sum()
}

/** Result of fitting an animated sticker under the size limit. */
sealed interface AnimatedFitResult {
    /**
     * [fps] and [durationMs] say what was kept: they are lower than asked when the clip had to
     * drop frames or be shortened to fit.
     */
    data class Success(
        val bytes: ByteArray,
        val quality: Int,
        val fps: Int,
        val durationMs: Int,
        val frameCount: Int,
    ) : AnimatedFitResult {
        override fun equals(other: Any?): Boolean = other is Success && quality == other.quality &&
            fps == other.fps && durationMs == other.durationMs && frameCount == other.frameCount &&
            bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = ((quality * 31 + fps) * 31 + durationMs) * 31 + bytes.contentHashCode()
    }

    data class TooLarge(val smallestSize: Int, val limitBytes: Int) : AnimatedFitResult
}

/**
 * Fits an animation under a byte limit, as WhatsApp requires: first lower quality, then fps
 * (20 → 15 → 10), then the number of frames (the clip is shortened from the end).
 *
 * Encoding is slow, so steps whose predicted size is clearly too large are skipped. The
 * prediction scales the size measured at the same quality by the frame count.
 */
object AnimatedSizeFitter {
    val FPS_STEPS: List<Int> = listOf(20, 15, 10)
    val QUALITY_STEPS: List<Int> = listOf(75, 60, 45, 30, 20)

    /** Fractions of the clip kept when even 10 fps at the lowest quality is too large. */
    val SHORTEN_STEPS: List<Float> = listOf(0.75f, 0.5f)

    /** WhatsApp ignores frames shorter than this. */
    const val MIN_FRAME_MS = 8

    /** A predicted size this much above the limit is not worth encoding. */
    private const val SKIP_MARGIN = 1.15f

    /**
     * @param sourceFps the rate [frameCount] frames were sampled at (usually the chosen fps).
     * @param encode encodes the frames at [FramePlan.indices] (indices into the source frames)
     *   with [FramePlan.durationsMs] at the given quality.
     */
    fun fit(
        frameCount: Int,
        sourceFps: Int,
        maxBytes: Int = StickerSpec.ANIMATED_MAX_BYTES,
        fpsSteps: List<Int> = FPS_STEPS,
        qualitySteps: List<Int> = QUALITY_STEPS,
        encode: (plan: FramePlan, quality: Int) -> ByteArray,
    ): AnimatedFitResult {
        require(frameCount > 0) { "frameCount must be positive" }
        require(sourceFps > 0) { "sourceFps must be positive" }
        require(qualitySteps.isNotEmpty()) { "qualitySteps must not be empty" }
        val clipMs = frameCount * 1000 / sourceFps
        val rates = (listOf(sourceFps) + fpsSteps.filter { it < sourceFps }).distinct().sortedDescending()

        val bytesPerFrame = mutableMapOf<Int, Float>()
        var smallest = Int.MAX_VALUE

        fun attempt(plan: FramePlan, quality: Int, fps: Int, force: Boolean): AnimatedFitResult.Success? {
            val frames = plan.indices.size
            val predicted = bytesPerFrame[quality]?.let { it * frames }
            if (!force && predicted != null && predicted > maxBytes * SKIP_MARGIN) return null
            val bytes = encode(plan, quality)
            bytesPerFrame[quality] = bytes.size.toFloat() / frames
            smallest = minOf(smallest, bytes.size)
            return if (bytes.size <= maxBytes) {
                AnimatedFitResult.Success(bytes, quality, fps, plan.durationMs, frames)
            } else {
                null
            }
        }

        for (fps in rates) {
            val plan = plan(frameCount, sourceFps, fps, clipMs)
            for ((i, quality) in qualitySteps.withIndex()) {
                // The lowest quality of the lowest rate is always measured, so the error is exact.
                val force = fps == rates.last() && i == qualitySteps.lastIndex
                attempt(plan, quality, fps, force)?.let { return it }
            }
        }
        val lowestFps = rates.last()
        val lowestQuality = qualitySteps.last()
        for (fraction in SHORTEN_STEPS) {
            val keepMs = (clipMs * fraction).roundToInt()
            val plan = plan(frameCount, sourceFps, lowestFps, keepMs)
            if (plan.indices.isEmpty()) break
            attempt(plan, lowestQuality, lowestFps, force = true)?.let { return it }
        }
        return AnimatedFitResult.TooLarge(smallest, maxBytes)
    }

    /**
     * Picks frames for [fps] out of [frameCount] frames sampled at [sourceFps], covering the
     * first [lengthMs]. Durations add up to the covered time exactly (no drift).
     */
    fun plan(frameCount: Int, sourceFps: Int, fps: Int, lengthMs: Int): FramePlan {
        require(fps in 1..sourceFps) { "fps must be between 1 and the source rate" }
        val count = ((lengthMs * fps) / 1000f).roundToInt().coerceIn(1, maxOf(1, frameCount * fps / sourceFps))
        val indices = List(count) { i -> ((i * sourceFps.toFloat() / fps).roundToInt()).coerceAtMost(frameCount - 1) }
        val durations = List(count) { i ->
            val start = (i * 1000f / fps).roundToInt()
            val end = ((i + 1) * 1000f / fps).roundToInt()
            maxOf(MIN_FRAME_MS, end - start)
        }
        return FramePlan(indices, durations)
    }
}
