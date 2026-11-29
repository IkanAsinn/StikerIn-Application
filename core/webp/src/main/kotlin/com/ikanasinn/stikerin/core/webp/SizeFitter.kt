package com.ikanasinn.stikerin.core.webp

/** Result of fitting an encoded image under a byte limit. */
sealed interface FitResult {
    data class Success(val bytes: ByteArray, val quality: Int) : FitResult {
        override fun equals(other: Any?): Boolean =
            other is Success && quality == other.quality && bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = 31 * quality + bytes.contentHashCode()
    }

    /** Even the lowest quality produced [smallestSize] bytes, above [limitBytes]. */
    data class TooLarge(val smallestSize: Int, val limitBytes: Int) : FitResult
}

/**
 * Lowers encoder quality step by step until the output fits under the limit.
 * The animated variant (fps 20 → 15 → 10, then fewer frames) is added in phase 4.
 */
object SizeFitter {
    /** Quality steps, best first. 100 is skipped: on API < 30 WEBP at 100 means lossless. */
    val DEFAULT_QUALITY_STEPS: List<Int> = listOf(95, 90, 85, 80, 75, 70, 60, 50, 40, 30, 20, 10, 5)

    fun fitStatic(
        maxBytes: Int,
        qualitySteps: List<Int> = DEFAULT_QUALITY_STEPS,
        encode: (quality: Int) -> ByteArray,
    ): FitResult {
        require(qualitySteps.isNotEmpty()) { "qualitySteps must not be empty" }
        require(maxBytes > 0) { "maxBytes must be positive" }
        var smallest = Int.MAX_VALUE
        for (quality in qualitySteps) {
            val bytes = encode(quality)
            if (bytes.size <= maxBytes) return FitResult.Success(bytes, quality)
            smallest = minOf(smallest, bytes.size)
        }
        return FitResult.TooLarge(smallestSize = smallest, limitBytes = maxBytes)
    }
}
