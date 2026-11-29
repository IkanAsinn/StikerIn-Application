package com.ikanasinn.stikerin.core.fonts

/** Cheap checks on font bytes before they are stored. */
internal object FontFiles {
    /** 20 MB: larger files are almost certainly not a single font. */
    const val MAX_BYTES = 20 * 1024 * 1024

    /** True for TrueType, OpenType (CFF) and TrueType collections, by their magic number. */
    fun looksLikeFont(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val tag = bytes.copyOfRange(0, 4)
        return tag.contentEquals(byteArrayOf(0, 1, 0, 0)) ||
            tag.contentEquals("OTTO".toByteArray()) ||
            tag.contentEquals("true".toByteArray()) ||
            tag.contentEquals("ttcf".toByteArray())
    }

    fun extension(bytes: ByteArray): String =
        if (bytes.size >= 4 && bytes.copyOfRange(0, 4).contentEquals("OTTO".toByteArray())) "otf" else "ttf"

    /** "My Font.ttf" → "My Font"; falls back to [fallback] for an empty or missing name. */
    fun displayName(fileName: String?, fallback: String): String {
        val base = fileName?.substringAfterLast('/')?.substringBeforeLast('.')?.trim().orEmpty()
        return base.ifEmpty { fallback }.take(MAX_NAME)
    }

    private const val MAX_NAME = 40
}
