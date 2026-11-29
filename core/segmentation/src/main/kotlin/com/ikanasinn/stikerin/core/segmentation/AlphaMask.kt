package com.ikanasinn.stikerin.core.segmentation

/**
 * An 8-bit alpha mask: 0 = fully removed, 255 = fully kept. Row-major, [width] x [height].
 * Mutable on purpose (brush strokes edit it in place); use [copy] for snapshots.
 */
class AlphaMask(val width: Int, val height: Int, val alpha: ByteArray = ByteArray(width * height)) {
    init {
        require(width > 0 && height > 0) { "Mask size must be positive" }
        require(alpha.size == width * height) { "Expected ${width * height} values, got ${alpha.size}" }
    }

    operator fun get(x: Int, y: Int): Int = alpha[y * width + x].toInt() and 0xFF

    operator fun set(x: Int, y: Int, value: Int) {
        alpha[y * width + x] = value.coerceIn(0, 255).toByte()
    }

    fun copy(): AlphaMask = AlphaMask(width, height, alpha.copyOf())

    /** True when every pixel is kept, i.e. the mask changes nothing. */
    val isFullyOpaque: Boolean get() = alpha.all { it == OPAQUE }

    override fun equals(other: Any?): Boolean =
        other is AlphaMask && other.width == width && other.height == height && other.alpha.contentEquals(alpha)

    override fun hashCode(): Int = 31 * (31 * width + height) + alpha.contentHashCode()

    companion object {
        private const val OPAQUE: Byte = -1 // 0xFF

        fun opaque(width: Int, height: Int) = AlphaMask(width, height, ByteArray(width * height) { OPAQUE })
    }
}
