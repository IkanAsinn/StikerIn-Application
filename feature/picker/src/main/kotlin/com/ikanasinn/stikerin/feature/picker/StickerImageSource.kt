package com.ikanasinn.stikerin.feature.picker

import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.CropMath
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import kotlin.math.max

/** Decodes the picked photo and renders the crop. Behind an interface for tests. */
interface StickerImageSource {
    /** Decodes [uri] (EXIF rotation applied) to a software bitmap, longest side ≤ [maxSide]. */
    fun decode(uri: Uri, maxSide: Int = 2048): Bitmap

    /** Renders the cropped square at [size] px with transparency outside the image. */
    fun render(source: Bitmap, crop: CropState, size: Int = 512): Bitmap
}

class AndroidStickerImageSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : StickerImageSource {
    override fun decode(uri: Uri, maxSide: Int): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                val ratio = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                    (info.size.height * ratio).toInt().coerceAtLeast(1),
                )
            }
        }
    }

    override fun render(source: Bitmap, crop: CropState, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val t = CropMath.transform(source.width, source.height, size.toFloat(), crop)
        val matrix = Matrix().apply {
            setScale(t.scale, t.scale)
            postTranslate(t.dx, t.dy)
        }
        Canvas(out).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PickerModule {
    @Binds
    abstract fun bindImageSource(impl: AndroidStickerImageSource): StickerImageSource
}
