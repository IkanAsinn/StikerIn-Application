package com.ikanasinn.stikerin.feature.editor.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.math.max

/** Decodes pictures for image layers, longest side at most 512 px. Behind an interface for tests. */
interface LayerImageLoader {
    suspend fun fromUri(uri: Uri): Bitmap?
    suspend fun fromFile(path: String): Bitmap?
}

class AndroidLayerImageLoader @Inject constructor(
    @ApplicationContext private val context: Context,
) : LayerImageLoader {
    override suspend fun fromUri(uri: Uri): Bitmap? = decode(ImageDecoder.createSource(context.contentResolver, uri))

    override suspend fun fromFile(path: String): Bitmap? =
        File(path).takeIf { it.isFile }?.let { decode(ImageDecoder.createSource(it)) }

    private suspend fun decode(source: ImageDecoder.Source): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val ratio = MAX_SIDE.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                    (info.size.height * ratio).toInt().coerceAtLeast(1),
                )
            }
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    }

    private companion object {
        const val MAX_SIDE = 512
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class EditorModule {
    @Binds
    abstract fun bindLayerImageLoader(impl: AndroidLayerImageLoader): LayerImageLoader
}
