package com.ikanasinn.stikerin.core.effects

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.ikanasinn.stikerin.core.model.QualityEffect
import java.io.ByteArrayOutputStream

/**
 * The "meme burik" quality pipeline, applied at render time:
 * 1. shrink to [QualityEffect.resolutionPx] (alpha shrinks too, so edges turn jagged),
 * 2. JPEG-compress the RGB only and decode it again (JPEG has no transparency),
 * 3. boost saturation and add grain,
 * 4. scale back up to the original size with nearest-neighbour.
 */
object QualityEffects {
    /** Returns a new bitmap the size of [image]; [image] is not modified. */
    fun apply(image: Bitmap, effect: QualityEffect, seed: Int = DEFAULT_SEED): Bitmap {
        val width = image.width
        val height = image.height
        val small = Pixelate.shrink(image, effect.resolutionPx)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)

        val (alpha, rgb) = PixelOps.splitAlpha(pixels)
        PixelOps.fillTransparent(alpha, rgb)
        val crushed = JpegCrush.apply(rgb, small.width, small.height, effect.jpegQuality)
        PixelOps.saturate(crushed, effect.saturation.coerceIn(MIN_SATURATION, MAX_SATURATION))
        PixelOps.addNoise(crushed, effect.noise, seed)

        val joined = PixelOps.joinAlpha(alpha, crushed)
        val processed = Bitmap.createBitmap(joined, small.width, small.height, Bitmap.Config.ARGB_8888)
        return Pixelate.grow(processed, width, height)
    }

    /** True when [effect] changes nothing (so it can be stored as null). */
    fun isIdentity(effect: QualityEffect): Boolean =
        effect.resolutionPx >= MAX_RESOLUTION && effect.jpegQuality >= MAX_QUALITY &&
            effect.saturation == 0f && effect.noise <= 0f

    const val MIN_RESOLUTION = 16
    const val MAX_RESOLUTION = 512
    const val MIN_QUALITY = 1
    const val MAX_QUALITY = 100
    const val MIN_SATURATION = -1f
    const val MAX_SATURATION = 2f

    /** Fixed grain seed: re-rendering the same sticker gives the same pixels. */
    const val DEFAULT_SEED = 0x5715
}

/** Down- and up-scaling for the pixelated look. */
object Pixelate {
    /** Filtered shrink so colours (and alpha) average out; returns [image] if it is already small. */
    fun shrink(image: Bitmap, resolutionPx: Int): Bitmap {
        val target = resolutionPx.coerceIn(QualityEffects.MIN_RESOLUTION, QualityEffects.MAX_RESOLUTION)
        val longest = maxOf(image.width, image.height)
        if (target >= longest) return image
        val w = (image.width.toLong() * target / longest).toInt().coerceAtLeast(1)
        val h = (image.height.toLong() * target / longest).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(image, w, h, true)
    }

    /** Nearest-neighbour grow, so each small pixel becomes a hard-edged block. */
    fun grow(image: Bitmap, width: Int, height: Int): Bitmap {
        if (image.width == width && image.height == height) return image
        val src = IntArray(image.width * image.height)
        image.getPixels(src, 0, image.width, 0, 0, image.width, image.height)
        val out = IntArray(width * height)
        for (y in 0 until height) {
            val sy = (y.toLong() * image.height / height).toInt()
            for (x in 0 until width) {
                val sx = (x.toLong() * image.width / width).toInt()
                out[y * width + x] = src[sy * image.width + sx]
            }
        }
        return Bitmap.createBitmap(out, width, height, Bitmap.Config.ARGB_8888)
    }
}

/** JPEG compression artefacts on opaque RGB pixels. */
object JpegCrush {
    /** Returns new pixels; [rgb] is returned unchanged (as a copy) at quality 100. */
    fun apply(rgb: IntArray, width: Int, height: Int, quality: Int): IntArray {
        val q = quality.coerceIn(QualityEffects.MIN_QUALITY, QualityEffects.MAX_QUALITY)
        if (q >= QualityEffects.MAX_QUALITY) return rgb.copyOf()
        val bitmap = Bitmap.createBitmap(rgb, width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, q, out)) { "JPEG compression failed" }
        val bytes = out.toByteArray()
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val decoded = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) { "JPEG decode failed" }
        val pixels = IntArray(width * height)
        decoded.getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels
    }
}
