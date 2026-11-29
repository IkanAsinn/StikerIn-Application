package com.ikanasinn.stikerin.feature.editor.canvas

import androidx.compose.ui.geometry.Offset
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CanvasGeometryTest {
    private fun geometry(zoom: Float = 1f, pan: Offset = Offset.Zero, width: Float = 1000f, height: Float = 600f) =
        CanvasGeometry(width, height, maskSize = 512, zoom = zoom, pan = pan)

    @Test
    fun atZoomOne_stickerFitsShortSideAndIsCentered() {
        val g = geometry()
        val rect = g.stickerRect()
        assertThat(rect.width).isWithin(0.01f).of(600f * 0.92f)
        assertThat(rect.center.x).isWithin(0.01f).of(500f)
        assertThat(rect.center.y).isWithin(0.01f).of(300f)
        assertThat(g.scale).isWithin(0.0001f).of(600f * 0.92f / 512f)
    }

    @Test
    fun toMask_mapsCornersAndCenter() {
        val g = geometry(zoom = 2f, pan = Offset(40f, -20f))
        val rect = g.stickerRect()
        val topLeft = g.toMask(rect.topLeft)
        val bottomRight = g.toMask(rect.bottomRight)
        val center = g.toMask(rect.center)
        assertThat(topLeft.x).isWithin(0.01f).of(0f)
        assertThat(topLeft.y).isWithin(0.01f).of(0f)
        assertThat(bottomRight.x).isWithin(0.01f).of(512f)
        assertThat(bottomRight.y).isWithin(0.01f).of(512f)
        assertThat(center.x).isWithin(0.01f).of(256f)
        assertThat(center.y).isWithin(0.01f).of(256f)
    }

    @Test
    fun zoom_scalesLinearly() {
        assertThat(geometry(zoom = 3f).scale).isWithin(0.0001f).of(geometry().scale * 3f)
    }

    @Test
    fun clampPan_keepsStickerReachable() {
        val g = geometry()
        val half = 600f * 0.92f * 2f / 2f
        val clamped = g.clampPan(Offset(10_000f, -10_000f), newZoom = 2f)
        assertThat(clamped.x).isWithin(0.01f).of(half)
        assertThat(clamped.y).isWithin(0.01f).of(-half)
        assertThat(g.clampPan(Offset(12f, -8f), newZoom = 2f)).isEqualTo(Offset(12f, -8f))
    }

    @Test
    fun panFromLargerCanvas_isClampedForSmallerOne() {
        // E.g. a pan saved in landscape, restored after rotating to a narrower canvas.
        val g = geometry(zoom = 1f, pan = Offset(900f, 0f), width = 400f, height = 700f)
        assertThat(g.pan.x).isWithin(0.01f).of(400f * 0.92f / 2f)
        assertThat(g.stickerRect().center.x).isWithin(0.01f).of(200f + g.pan.x)
    }
}
