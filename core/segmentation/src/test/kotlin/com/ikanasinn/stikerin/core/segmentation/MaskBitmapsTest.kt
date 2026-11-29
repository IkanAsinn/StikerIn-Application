package com.ikanasinn.stikerin.core.segmentation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MaskBitmapsTest {

    private fun halfMask(size: Int) = AlphaMask(size, size).apply {
        for (y in 0 until size) for (x in 0 until size / 2) this[x, y] = 255
    }

    @Test
    fun applyMask_keepsColorWhereMaskIsOpaque_andClearsElsewhere() {
        val source = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

        val out = MaskBitmaps.applyMask(source, halfMask(8))

        assertThat(Color.alpha(out.getPixel(1, 4))).isEqualTo(255)
        assertThat(Color.red(out.getPixel(1, 4))).isEqualTo(255)
        assertThat(Color.alpha(out.getPixel(6, 4))).isEqualTo(0)
    }

    @Test
    fun png_roundTripsExactly() {
        val mask = AlphaMask(5, 3).apply { for (i in alpha.indices) alpha[i] = (i * 17).toByte() }

        val png = MaskBitmaps.encodePng(mask)
        val decoded = MaskBitmaps.fromBitmap(BitmapFactory.decodeByteArray(png, 0, png.size))

        assertThat(decoded).isEqualTo(mask)
    }

    @Test
    fun alphaBitmap_matchesMaskValues() {
        val mask = halfMask(4)
        val bitmap = MaskBitmaps.toAlphaBitmap(mask)
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.ALPHA_8)
        assertThat(Color.alpha(bitmap.getPixel(0, 0))).isEqualTo(255)
        assertThat(Color.alpha(bitmap.getPixel(3, 0))).isEqualTo(0)
    }
}
