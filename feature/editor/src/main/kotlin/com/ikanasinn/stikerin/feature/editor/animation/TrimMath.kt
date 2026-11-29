package com.ikanasinn.stikerin.feature.editor.animation

import com.ikanasinn.stikerin.core.model.StickerSource

/** Keeps a trim range valid while its handles are dragged. */
object TrimMath {
    /**
     * Returns a valid (start, end) for a source of [durationMs]: inside the source, at least
     * [StickerSource.Animated.MIN_DURATION_MS] long (or the whole source if shorter), at most
     * [StickerSource.Animated.MAX_DURATION_MS]. The handle that moved (compared with
     * [previousStart]) keeps its place; the other one follows when a limit is hit.
     */
    fun adjust(start: Long, end: Long, previousStart: Long, durationMs: Long): Pair<Long, Long> {
        val total = maxOf(1L, durationMs)
        val minLength = minOf(StickerSource.Animated.MIN_DURATION_MS, total)
        val maxLength = minOf(StickerSource.Animated.MAX_DURATION_MS, total)
        val startMoved = start != previousStart
        var s = start.coerceIn(0, total)
        var e = end.coerceIn(0, total)
        if (startMoved) {
            s = s.coerceAtMost(total - minLength)
            e = e.coerceIn(s + minLength, s + maxLength)
        } else {
            e = e.coerceAtLeast(minLength)
            s = s.coerceIn(e - maxLength, e - minLength)
        }
        return s to e
    }
}
