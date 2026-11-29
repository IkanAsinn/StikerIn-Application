package com.ikanasinn.stikerin.core.effects

import android.graphics.Bitmap
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.model.QualityEffect
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QualityEffectsTest {
    /** Left half opaque gradient, right half transparent. */
    private fun sample(size: Int = 512): Bitmap {
        val pixels = IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            if (x < size / 2) Color.argb(255, x % 256, y % 256, (x + y) % 256) else Color.TRANSPARENT
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun Bitmap.pixels(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun effect(res: Int = 512, q: Int = 100, sat: Float = 0f, noise: Float = 0f) =
        QualityEffect(res, q, sat, noise, keepTextSharp = false)

    @Test
    fun output_keepsSize() {
        val out = QualityEffects.apply(sample(), effect(res = 48, q = 10, sat = 1f, noise = 0.5f))
        assertThat(out.width).isEqualTo(512)
        assertThat(out.height).isEqualTo(512)
    }

    @Test
    fun pixelate_makesHardBlocks() {
        val out = QualityEffects.apply(sample(), effect(res = 16)).pixels()
        // 512 / 16 = 32 px blocks: every pixel in a block equals the block's first pixel.
        for (y in 0 until 32) for (x in 0 until 32) assertThat(out[y * 512 + x]).isEqualTo(out[0])
        assertThat(out[32]).isNotEqualTo(out[0])
    }

    @Test
    fun transparentAreaStaysTransparent_opaqueStaysOpaque() {
        val out = QualityEffects.apply(sample(), effect(res = 48, q = 5, sat = 1.5f, noise = 0.5f)).pixels()
        assertThat(out[100 * 512 + 500] ushr 24).isEqualTo(0)
        assertThat(out[100 * 512 + 20] ushr 24).isEqualTo(255)
    }

    @Test
    fun jpeg_doesNotDarkenEdgesNextToTransparency() {
        // A white square on a transparent background: the old black fill gave its edge a dark halo.
        val size = 128
        val pixels = IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            if (x in 37..90 && y in 37..90) Color.WHITE else Color.TRANSPARENT
        }
        val source = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)

        val out = QualityEffects.apply(source, effect(res = size, q = 5)).pixels()

        val visible = out.filter { it ushr 24 == 255 }
        assertThat(visible).isNotEmpty()
        visible.forEach { assertThat(Color.red(it) + Color.green(it) + Color.blue(it)).isAtLeast(3 * 200) }
    }

    @Test
    fun jpeg_lowQuality_changesPixels_highQualityDoesNot() {
        val source = sample()
        val crushed = QualityEffects.apply(source, effect(q = 5)).pixels()
        val untouched = QualityEffects.apply(source, effect(q = 100)).pixels()
        assertThat(crushed).isNotEqualTo(source.pixels())
        assertThat(untouched).isEqualTo(source.pixels())
    }

    @Test
    fun sameInput_sameOutput() {
        val e = effect(res = 64, q = 20, sat = 0.5f, noise = 0.8f)
        assertThat(QualityEffects.apply(sample(), e).pixels()).isEqualTo(QualityEffects.apply(sample(), e).pixels())
    }

    @Test
    fun identity_detection() {
        assertThat(QualityEffects.isIdentity(EffectPreset.Neutral)).isTrue()
        assertThat(QualityEffects.isIdentity(effect(res = 256))).isFalse()
        assertThat(QualityEffects.isIdentity(effect(noise = 0.1f))).isFalse()
    }

    @Test
    fun presets_matchAndRoundTrip() {
        assertThat(EffectPreset.matching(null)).isEqualTo(EffectPreset.Original)
        assertThat(EffectPreset.matching(EffectPreset.Neutral)).isEqualTo(EffectPreset.Original)
        EffectPreset.entries.filter { it.effect != null }.forEach { preset ->
            assertThat(EffectPreset.matching(preset.effect)).isEqualTo(preset)
            assertThat(EffectPreset.matching(preset.effect!!.copy(keepTextSharp = true))).isEqualTo(preset)
        }
        assertThat(EffectPreset.Burik.effect!!.resolutionPx).isEqualTo(48)
        assertThat(EffectPreset.Pixel.effect!!.resolutionPx).isEqualTo(24)
        assertThat(EffectPreset.DeepFried.effect!!.jpegQuality).isEqualTo(5)
        assertThat(EffectPreset.matching(effect(res = 100))).isNull()
    }
}
