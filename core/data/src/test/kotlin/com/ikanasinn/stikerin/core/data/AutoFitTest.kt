package com.ikanasinn.stikerin.core.data

import android.graphics.Rect
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.AutoFit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoFitTest {
    private fun pixels(size: Int, fill: (x: Int, y: Int) -> Int): IntArray =
        IntArray(size * size) { fill(it % size, it / size) }

    private fun opaque(alpha: Int = 255) = (alpha shl 24) or 0xFF0000

    @Test
    fun contentBounds_isTheBoxAroundTheOpaquePixels() {
        val box = pixels(100) { x, y -> if (x in 20..39 && y in 50..59) opaque() else 0 }
        assertThat(AutoFit.contentBounds(box, 100, 100)).isEqualTo(Rect(20, 50, 40, 60))
    }

    @Test
    fun contentBounds_ignoresNearlyTransparentPixels() {
        val box = pixels(100) { x, y ->
            when {
                x in 40..59 && y in 40..59 -> opaque()
                x == 2 && y == 2 -> opaque(alpha = AutoFit.ALPHA_THRESHOLD - 1)
                else -> 0
            }
        }
        assertThat(AutoFit.contentBounds(box, 100, 100)).isEqualTo(Rect(40, 40, 60, 60))
    }

    @Test
    fun contentBounds_isNullWhenEverythingIsTransparent() {
        assertThat(AutoFit.contentBounds(IntArray(100 * 100), 100, 100)).isNull()
    }

    @Test
    fun plan_enlargesASmallSubjectAroundItsCenter() {
        val plan = AutoFit.plan(Rect(206, 156, 306, 256), 512)!!
        assertThat(plan.centerX).isEqualTo(256f)
        assertThat(plan.centerY).isEqualTo(206f)
        // The longer side (100) ends up at 92% of the canvas.
        assertThat(plan.zoom * 100f).isWithin(0.01f).of(512f * (1f - 2f * AutoFit.MARGIN))
    }

    @Test
    fun plan_isLimitedForATinySubject() {
        assertThat(AutoFit.plan(Rect(250, 250, 256, 256), 512)!!.zoom).isEqualTo(AutoFit.MAX_ZOOM)
    }

    @Test
    fun plan_leavesAFilledStickerAlone() {
        assertThat(AutoFit.plan(Rect(0, 0, 512, 512), 512)).isNull()
        // A wide picture that already uses the full width cannot get any larger.
        assertThat(AutoFit.plan(Rect(0, 112, 512, 400), 512)).isNull()
    }

    @Test
    fun plan_neverZoomsByOnlyAFewPercent() {
        assertThat(AutoFit.plan(Rect(28, 28, 484, 484), 512)).isNull() // 89%
        assertThat(AutoFit.plan(Rect(36, 36, 476, 476), 512)!!.zoom).isGreaterThan(1.05f) // 86%
    }

    @Test
    fun plan_isNullWithoutContent() {
        assertThat(AutoFit.plan(null, 512)).isNull()
    }
}
