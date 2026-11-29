package com.ikanasinn.stikerin.feature.editor.canvas

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import org.junit.Test

class LayerGeometryTest {
    private fun layer(x: Float = 256f, y: Float = 256f, scale: Float = 1f, rotation: Float = 0f) = Layer.Image(
        id = "a", path = "", maskPath = null, opacity = 1f, x = x, y = y, scale = scale, rotationDeg = rotation,
    )

    private val box = LocalRect(-50f, -20f, 50f, 20f)

    private fun assertNear(actual: MaskPoint, x: Float, y: Float) {
        assertThat(actual.x).isWithin(0.01f).of(x)
        assertThat(actual.y).isWithin(0.01f).of(y)
    }

    @Test
    fun toLocal_undoesTranslationRotationAndScale() {
        val l = layer(x = 100f, y = 200f, scale = 2f, rotation = 90f)
        // Local (10, 0) → scaled (20, 0) → rotated 90° → (0, 20) → moved.
        assertNear(LayerGeometry.toSticker(l, MaskPoint(10f, 0f)), 100f, 220f)
        assertNear(LayerGeometry.toLocal(l, MaskPoint(100f, 220f)), 10f, 0f)
    }

    @Test
    fun roundTrip() {
        val l = layer(x = 30f, y = 400f, scale = 0.7f, rotation = -37f)
        val p = MaskPoint(12f, -33f)
        val back = LayerGeometry.toLocal(l, LayerGeometry.toSticker(l, p))
        assertNear(back, p.x, p.y)
    }

    @Test
    fun hit_respectsRotation() {
        val straight = layer()
        assertThat(LayerGeometry.hit(straight, box, MaskPoint(300f, 256f))).isTrue()
        assertThat(LayerGeometry.hit(straight, box, MaskPoint(256f, 300f))).isFalse()
        val rotated = layer(rotation = 90f)
        assertThat(LayerGeometry.hit(rotated, box, MaskPoint(300f, 256f))).isFalse()
        assertThat(LayerGeometry.hit(rotated, box, MaskPoint(256f, 300f))).isTrue()
        // Slop is in sticker pixels.
        assertThat(LayerGeometry.hit(straight, box, MaskPoint(256f, 280f), slop = 5f)).isTrue()
    }

    @Test
    fun corners_followTransform() {
        val corners = LayerGeometry.corners(layer(scale = 2f), box)
        assertNear(corners[0], 156f, 216f)
        assertNear(corners[2], 356f, 296f)
    }

    @Test
    fun transform_appliesAndClamps() {
        val moved = LayerGeometry.transform(layer(), dx = 10f, dy = -6f, zoom = 2f, rotationDeg = 30f)
        assertThat(moved.x).isEqualTo(266f)
        assertThat(moved.y).isEqualTo(250f)
        assertThat(moved.scale).isEqualTo(2f)
        assertThat(moved.rotationDeg).isEqualTo(30f)

        val extreme = LayerGeometry.transform(layer(), dx = 5000f, dy = -5000f, zoom = 1000f, rotationDeg = 200f)
        assertThat(extreme.x).isEqualTo(640f)
        assertThat(extreme.y).isEqualTo(-128f)
        assertThat(extreme.scale).isEqualTo(LayerGeometry.MAX_SCALE)
        assertThat(extreme.rotationDeg).isEqualTo(-160f)
    }
}
