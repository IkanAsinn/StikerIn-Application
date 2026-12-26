package com.ikanasinn.stikerin.core.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.effects.EffectPreset
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.Shadow
import com.ikanasinn.stikerin.core.model.Stroke
import com.ikanasinn.stikerin.core.model.TextAlign
import com.ikanasinn.stikerin.core.model.TextBackground
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickerRendererTest {
    private val renderer = StickerRenderer(TypefaceResolver { Typeface.DEFAULT })

    private fun solid(color: Int, w: Int = 512, h: Int = 512): Bitmap =
        Bitmap.createBitmap(IntArray(w * h) { color }, w, h, Bitmap.Config.ARGB_8888)

    private val transparent = solid(Color.TRANSPARENT)

    private fun text(
        content: String = "HALO",
        x: Float = 256f,
        y: Float = 256f,
        size: Float = 80f,
        curve: Float = 0f,
        hidden: Boolean = false,
        outline: Stroke? = null,
        background: TextBackground? = null,
    ) = Layer.Text(
        id = "t1", text = content, fontId = "any", sizeSp = size, colorArgb = Color.RED, bold = false,
        allCaps = false, align = TextAlign.CENTER, letterSpacingEm = 0f, lineHeight = 1.2f, curveDeg = curve,
        outline = outline, shadow = null, background = background,
        x = x, y = y, scale = 1f, rotationDeg = 0f, hidden = hidden,
    )

    private fun image(id: String = "i1", opacity: Float = 1f, x: Float = 256f, scale: Float = 1f) = Layer.Image(
        id = id, path = "", maskPath = null, opacity = opacity, x = x, y = 256f, scale = scale, rotationDeg = 0f,
    )

    private fun Bitmap.alphaIn(x0: Int, y0: Int, x1: Int, y1: Int): Int {
        var max = 0
        for (y in y0 until y1) for (x in x0 until x1) max = maxOf(max, getPixel(x, y) ushr 24)
        return max
    }

    @Test
    fun noLayers_noEffect_returnsBase() {
        val base = solid(Color.BLUE)
        val out = renderer.render(base, emptyList(), emptyMap(), null)
        assertThat(out.width).isEqualTo(512)
        assertThat(out.getPixel(10, 10)).isEqualTo(Color.BLUE)
    }

    @Test
    fun textLayer_drawsAroundItsPosition_only() {
        val out = renderer.render(transparent, listOf(text(x = 128f, y = 128f)), emptyMap(), null)
        assertThat(out.alphaIn(48, 88, 208, 168)).isGreaterThan(200)
        assertThat(out.alphaIn(300, 300, 512, 512)).isEqualTo(0)
    }

    @Test
    fun hiddenLayer_isNotDrawn() {
        val out = renderer.render(transparent, listOf(text(hidden = true)), emptyMap(), null)
        assertThat(out.alphaIn(0, 0, 512, 512)).isEqualTo(0)
    }

    @Test
    fun layers_drawBottomToTop_overBase() {
        val red = solid(Color.RED, 100, 100)
        val green = solid(Color.GREEN, 50, 50)
        val layers = listOf(image("a"), image("b"))
        val out = renderer.render(solid(Color.BLUE), layers, mapOf("a" to red, "b" to green), null)
        assertThat(out.getPixel(256, 256)).isEqualTo(Color.GREEN)
        assertThat(out.getPixel(215, 256)).isEqualTo(Color.RED)
        assertThat(out.getPixel(10, 10)).isEqualTo(Color.BLUE)
    }

    @Test
    fun imageLayer_opacityAndScale() {
        val out = renderer.render(transparent, listOf(image(opacity = 0.5f, scale = 2f)), mapOf("i1" to solid(Color.RED, 100, 100)), null)
        assertThat(out.getPixel(256, 256) ushr 24).isIn(120..135)
        // Scaled 2x: 200 px wide around the center.
        assertThat(out.getPixel(160, 256) ushr 24).isGreaterThan(100)
        assertThat(out.getPixel(140, 256) ushr 24).isEqualTo(0)
    }

    @Test
    fun bounds_growWithSize_outlineAndBackground() {
        val painter = renderer.painter
        val small = painter.localBounds(text(size = 40f))
        val big = painter.localBounds(text(size = 80f))
        assertThat(big.width()).isGreaterThan(small.width() * 1.8f)
        assertThat(small.centerX()).isWithin(0.5f).of(0f)
        val outlined = painter.localBounds(text(size = 40f, outline = Stroke(Color.BLACK, 4f)))
        assertThat(outlined.width()).isWithin(0.5f).of(small.width() + 8f)
        val boxed = painter.localBounds(text(size = 40f, background = TextBackground(Color.WHITE, 8f, 10f)))
        assertThat(boxed.height()).isWithin(0.5f).of(small.height() + 20f)
    }

    @Test
    fun curvedText_isCenteredAndTallerThanStraight() {
        val painter = renderer.painter
        val straight = painter.localBounds(text(content = "MELENGKUNG"))
        val curved = painter.localBounds(text(content = "MELENGKUNG", curve = 120f))
        assertThat(curved.height()).isGreaterThan(straight.height())
        assertThat(curved.centerX()).isWithin(0.5f).of(0f)
        assertThat(curved.centerY()).isWithin(0.5f).of(0f)
        val out = renderer.render(transparent, listOf(text(content = "MELENGKUNG", curve = -120f)), emptyMap(), null)
        assertThat(out.alphaIn(0, 0, 512, 512)).isGreaterThan(200)
    }

    @Test
    fun shadowAndBackground_render() {
        val layer = text(background = TextBackground(Color.WHITE, 12f, 8f)).copy(shadow = Shadow(Color.BLACK, 4f, 4f, 6f))
        val out = renderer.render(transparent, listOf(layer), emptyMap(), null)
        // The background box is opaque white at the layer's edge, away from the glyphs.
        val bounds = renderer.painter.localBounds(layer)
        val edgeX = (256 + bounds.left + 3).toInt()
        assertThat(out.getPixel(edgeX, 256)).isEqualTo(Color.WHITE)
    }

    @Test
    fun keepTextSharp_drawsTextAfterEffect() {
        val pixel = EffectPreset.Pixel.effect!!
        val layers = listOf(text())
        val plain = renderer.render(transparent, layers, emptyMap(), null)
        val sharp = renderer.render(transparent, layers, emptyMap(), pixel.copy(keepTextSharp = true))
        val blurry = renderer.render(transparent, layers, emptyMap(), pixel)
        assertThat(sharp.sameAs(plain)).isTrue()
        assertThat(blurry.sameAs(plain)).isFalse()
    }

    @Test
    fun identityEffect_changesNothing() {
        val base = solid(Color.BLUE)
        val out = renderer.render(base, emptyList(), emptyMap(), EffectPreset.Neutral)
        assertThat(out.sameAs(renderer.render(base, emptyList(), emptyMap(), null))).isTrue()
    }

    // region Auto fit

    /** A red [side] x [side] square, centered, on a transparent 512x512 canvas. */
    private fun smallSubject(side: Int = 100): Bitmap {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val from = (512 - side) / 2
        for (y in from until from + side) for (x in from until from + side) bitmap.setPixel(x, y, Color.RED)
        return bitmap
    }

    @Test
    fun autoFit_enlargesASmallSubjectToFillTheCanvas() {
        val result = renderer.renderStickerDetailed(smallSubject(), null, emptyList(), emptyMap(), null, autoFit = true)

        assertThat(result.zoomed).isTrue()
        // 100 px becomes 92% of 512, so the old corner area of the subject is now far from its edge.
        assertThat(result.bitmap.getPixel(40, 40)).isEqualTo(Color.RED)
        assertThat(result.bitmap.getPixel(470, 470)).isEqualTo(Color.RED)
        // The margin stays empty.
        assertThat(result.bitmap.getPixel(8, 256) ushr 24).isEqualTo(0)
        assertThat(result.bitmap.getPixel(256, 504) ushr 24).isEqualTo(0)
    }

    @Test
    fun autoFit_off_keepsTheSubjectSmall() {
        val result = renderer.renderStickerDetailed(smallSubject(), null, emptyList(), emptyMap(), null, autoFit = false)

        assertThat(result.zoomed).isFalse()
        assertThat(result.bitmap.getPixel(40, 40) ushr 24).isEqualTo(0)
        assertThat(result.bitmap.getPixel(256, 256)).isEqualTo(Color.RED)
    }

    @Test
    fun autoFit_leavesAFullPictureAlone() {
        val result = renderer.renderStickerDetailed(solid(Color.BLUE), null, emptyList(), emptyMap(), null, autoFit = true)

        assertThat(result.zoomed).isFalse()
        assertThat(result.bitmap.getPixel(0, 0)).isEqualTo(Color.BLUE)
    }

    @Test
    fun autoFit_leavesAPictureWithBarsAlone() {
        // Pas: a wide photo that uses the full width, with empty bars above and below.
        val wide = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        for (y in 112 until 400) for (x in 0 until 512) wide.setPixel(x, y, Color.GREEN)
        val result = renderer.renderStickerDetailed(wide, null, emptyList(), emptyMap(), null, autoFit = true)

        assertThat(result.zoomed).isFalse()
        assertThat(result.bitmap.getPixel(256, 50) ushr 24).isEqualTo(0)
    }

    @Test
    fun autoFit_aTransparentStickerStaysTransparent() {
        val result = renderer.renderStickerDetailed(transparent, null, emptyList(), emptyMap(), null, autoFit = true)

        assertThat(result.zoomed).isFalse()
        assertThat(result.bitmap.alphaIn(0, 0, 512, 512)).isEqualTo(0)
    }

    @Test
    fun autoFit_countsLayersWhenMeasuring() {
        // A text far from the subject: the zoom must keep both inside the canvas.
        val withText = renderer.renderStickerDetailed(
            smallSubject(), null, listOf(text(x = 256f, y = 460f, size = 60f)), emptyMap(), null, autoFit = true,
        )
        val without = renderer.renderStickerDetailed(smallSubject(), null, emptyList(), emptyMap(), null, autoFit = true)

        assertThat(withText.zoomed).isTrue()
        // The subject is zoomed less when there is more to fit, so its edge stays further from the border.
        assertThat(withText.bitmap.getPixel(40, 40) ushr 24).isEqualTo(0)
        assertThat(without.bitmap.getPixel(40, 40)).isEqualTo(Color.RED)
        // The text is still on the sticker.
        assertThat(withText.bitmap.alphaIn(0, 380, 512, 512)).isGreaterThan(0)
    }

    @Test
    fun autoFit_zoomsSharpTextDrawnAfterTheEffect() {
        val effect = EffectPreset.Burik.effect!!.copy(keepTextSharp = true)
        val layers = listOf(text(size = 40f))
        val plain = renderer.renderStickerDetailed(transparent, null, layers, emptyMap(), null, autoFit = true)
        val withEffect = renderer.renderStickerDetailed(transparent, null, layers, emptyMap(), effect, autoFit = true)

        assertThat(plain.zoomed).isTrue()
        assertThat(withEffect.zoomed).isTrue()
        // The text is all there is, and the effect skips it: same place, size and sharpness.
        assertThat(withEffect.bitmap.sameAs(plain.bitmap)).isTrue()
    }

    @Test
    fun autoFit_worksAtOtherOutputSizes() {
        val out = renderer.render(smallSubject(), emptyList(), emptyMap(), null, size = 256, autoFit = true)

        assertThat(out.width).isEqualTo(256)
        assertThat(out.getPixel(20, 20)).isEqualTo(Color.RED)
        assertThat(out.getPixel(235, 235)).isEqualTo(Color.RED)
        assertThat(out.getPixel(4, 128) ushr 24).isEqualTo(0)
    }

    // endregion
}
