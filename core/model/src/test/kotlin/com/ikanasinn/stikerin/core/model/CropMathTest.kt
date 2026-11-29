package com.ikanasinn.stikerin.feature.picker

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CropMathTest {
    private val eps = 1e-4f

    @Test
    fun fill_landscape_coversSquareCentered() {
        // 2000x1000 into 512: height fills, width overflows equally on both sides.
        val t = CropMath.transform(2000, 1000, 512f, CropMath.fill())
        assertThat(t.scale).isWithin(eps).of(0.512f)
        assertThat(t.dy).isWithin(eps).of(0f)
        assertThat(t.dx).isWithin(eps).of((512f - 2000 * 0.512f) / 2f)
    }

    @Test
    fun fit_landscape_containsWholeImage() {
        val crop = CropMath.fit(2000, 1000)
        assertThat(crop.zoom).isWithin(eps).of(0.5f)
        val t = CropMath.transform(2000, 1000, 512f, crop)
        assertThat(2000 * t.scale).isWithin(eps).of(512f)
        assertThat(t.dx).isWithin(eps).of(0f)
        assertThat(t.dy).isWithin(eps).of(128f)
    }

    @Test
    fun transform_isResolutionIndependent() {
        val crop = CropState(zoom = 1.7f, offsetX = 0.1f, offsetY = -0.2f)
        val small = CropMath.transform(1200, 900, 300f, crop)
        val big = CropMath.transform(1200, 900, 512f, crop)
        val ratio = 512f / 300f
        assertThat(big.scale).isWithin(eps).of(small.scale * ratio)
        assertThat(big.dx).isWithin(1e-2f).of(small.dx * ratio)
        assertThat(big.dy).isWithin(1e-2f).of(small.dy * ratio)
    }

    @Test
    fun pan_movesImageCenter() {
        val crop = CropMath.applyGesture(CropState(), 1000, 1000, 0f, 0f, panX = 0.1f, panY = -0.05f, zoomChange = 1f)
        assertThat(crop.offsetX).isWithin(eps).of(0.1f)
        assertThat(crop.offsetY).isWithin(eps).of(-0.05f)
    }

    @Test
    fun zoom_keepsPointUnderFingersFixed() {
        // Pinch around a point right of center: that image point stays at the same place.
        val start = CropState()
        val centroid = 0.25f
        val end = CropMath.applyGesture(start, 1000, 1000, centroid, 0f, 0f, 0f, zoomChange = 2f)
        val before = CropMath.transform(1000, 1000, 1f, start)
        val after = CropMath.transform(1000, 1000, 1f, end)
        val screenX = 0.5f + centroid
        val imageXBefore = (screenX - before.dx) / before.scale
        val imageXAfter = (screenX - after.dx) / after.scale
        assertThat(imageXAfter).isWithin(1e-2f).of(imageXBefore)
        assertThat(end.zoom).isWithin(eps).of(2f)
    }

    @Test
    fun zoom_isClampedBetweenFitAndMax() {
        val out = CropMath.applyGesture(CropState(), 2000, 1000, 0f, 0f, 0f, 0f, zoomChange = 0.01f)
        assertThat(out.zoom).isWithin(eps).of(0.5f)
        val inward = CropMath.applyGesture(CropState(), 2000, 1000, 0f, 0f, 0f, 0f, zoomChange = 100f)
        assertThat(inward.zoom).isWithin(eps).of(CropMath.MAX_ZOOM)
    }

    @Test
    fun offset_isClampedSoImageStaysInSquare() {
        val crop = CropMath.applyGesture(CropState(), 1000, 1000, 0f, 0f, panX = 3f, panY = -3f, zoomChange = 1f)
        assertThat(crop.offsetX).isWithin(eps).of(0.5f)
        assertThat(crop.offsetY).isWithin(eps).of(-0.5f)
    }

    @Test
    fun zoomedIn_canPanUntilImageEdgeMeetsSquareEdge() {
        // Square image at zoom 4 is 4 squares wide: its center may move 1.5 squares each way.
        val zoomed = CropState(zoom = 4f)
        val crop = CropMath.applyGesture(zoomed, 1000, 1000, 0f, 0f, panX = 10f, panY = -10f, zoomChange = 1f)
        assertThat(crop.offsetX).isWithin(eps).of(1.5f)
        assertThat(crop.offsetY).isWithin(eps).of(-1.5f)

        // At that offset the image's left edge sits exactly on the square's left edge.
        val t = CropMath.transform(1000, 1000, 1f, crop)
        assertThat(t.dx).isWithin(eps).of(0f)
    }

    @Test
    fun panorama_atFill_canReachBothEnds() {
        // 3000x1000 at fill is 3 squares wide: x may move ±1, y (exactly one square) keeps ±0.5.
        val crop = CropMath.applyGesture(CropState(), 3000, 1000, 0f, 0f, panX = -5f, panY = 5f, zoomChange = 1f)
        assertThat(crop.offsetX).isWithin(eps).of(-1f)
        assertThat(crop.offsetY).isWithin(eps).of(0.5f)
        val t = CropMath.transform(3000, 1000, 1f, crop)
        assertThat(t.dx + 3000 * t.scale).isWithin(eps).of(1f)
    }

    @Test
    fun maxOffset_neverBelowHalfSquare() {
        assertThat(CropMath.maxOffset(0.5f)).isWithin(eps).of(0.5f)
        assertThat(CropMath.maxOffset(1f)).isWithin(eps).of(0.5f)
        assertThat(CropMath.maxOffset(5f)).isWithin(eps).of(2f)
    }
}
