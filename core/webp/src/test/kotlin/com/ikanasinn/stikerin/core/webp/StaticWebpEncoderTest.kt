package com.ikanasinn.stikerin.core.webp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StaticWebpEncoderTest {
    private val encoder = StaticWebpEncoder()

    private fun noise(width: Int, height: Int, seed: Int = 1): Bitmap {
        val random = Random(seed)
        val pixels = IntArray(width * height) { Color.argb(255, random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    @Test
    fun output_isWebp512Square_underStaticLimit() {
        val result = encoder.encode(noise(512, 512))
        assertThat(result).isInstanceOf(FitResult.Success::class.java)
        val bytes = (result as FitResult.Success).bytes
        assertThat(bytes.size).isAtMost(StickerSpec.STATIC_MAX_BYTES)
        assertThat(String(bytes, 0, 4)).isEqualTo("RIFF")
        assertThat(String(bytes, 8, 4)).isEqualTo("WEBP")
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        assertThat(options.outWidth).isEqualTo(512)
        assertThat(options.outHeight).isEqualTo(512)
    }

    @Test
    fun nonSquareInput_isFittedTo512() {
        val bytes = (encoder.encode(noise(800, 300)) as FitResult.Success).bytes
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertThat(decoded.width).isEqualTo(512)
        assertThat(decoded.height).isEqualTo(512)
        // Letterbox area stays transparent.
        assertThat(Color.alpha(decoded.getPixel(256, 5))).isLessThan(16)
    }

    @Test
    fun noisyImage_needsLowerQualityThanFlatImage() {
        val flat = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val flatResult = encoder.encode(flat) as FitResult.Success
        val noisyResult = encoder.encode(noise(512, 512)) as FitResult.Success
        assertThat(flatResult.quality).isEqualTo(SizeFitter.DEFAULT_QUALITY_STEPS.first())
        assertThat(noisyResult.quality).isLessThan(flatResult.quality)
    }

    @Test
    fun impossibleLimit_returnsTooLarge() {
        val result = encoder.encode(noise(512, 512), maxBytes = 100)
        assertThat(result).isInstanceOf(FitResult.TooLarge::class.java)
    }

    @Test
    fun trayIcon_isPng96UnderLimit() {
        val png = TrayIconEncoder().encode(noise(512, 512))!!
        assertThat(png.size).isAtMost(StickerSpec.TRAY_MAX_BYTES)
        assertThat(png[1].toInt().toChar()).isEqualTo('P')
        val decoded = BitmapFactory.decodeByteArray(png, 0, png.size)
        assertThat(decoded.width).isEqualTo(96)
        assertThat(decoded.height).isEqualTo(96)
    }
}
