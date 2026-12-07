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
import com.ikanasinn.stikerin.core.media.FrameSource
import com.ikanasinn.stikerin.core.media.GifFrameSource
import com.ikanasinn.stikerin.core.media.VideoFrameSource
import com.ikanasinn.stikerin.core.model.Ids
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlin.math.max

/** What the user picked: a still image, or a GIF/video copied into the app's cache. */
sealed interface PickedMedia {
    data class Still(val bitmap: Bitmap) : PickedMedia

    /** [firstFrame] is for the crop preview; [file] is what gets saved. */
    data class Animated(val file: File, val isGif: Boolean, val firstFrame: Bitmap, val durationMs: Long) : PickedMedia
}

/** Decodes the picked photo and renders the crop. Behind an interface for tests. */
interface StickerImageSource {
    /**
     * Opens [uri]: a GIF with more than one frame or a video becomes [PickedMedia.Animated]
     * (copied to the cache, since the picker's permission does not last), anything else is
     * decoded like [decode].
     */
    fun open(uri: Uri): PickedMedia

    /** Deletes the cache copy of an animated pick that is no longer needed. */
    fun release(media: PickedMedia) {
        if (media is PickedMedia.Animated) release(media.file)
    }

    fun release(file: File) {
        file.delete()
    }

    /** Decodes [uri] (EXIF rotation applied) to a software bitmap, longest side ≤ [maxSide]. */
    fun decode(uri: Uri, maxSide: Int = 2048): Bitmap

    /** Renders the cropped square at [size] px with transparency outside the image. */
    fun render(source: Bitmap, crop: CropState, size: Int = 512): Bitmap
}

class AndroidStickerImageSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : StickerImageSource {
    override fun open(uri: Uri): PickedMedia {
        val type = context.contentResolver.getType(uri).orEmpty()
        val isGif = type == "image/gif"
        if (!isGif && !type.startsWith("video/")) return PickedMedia.Still(decode(uri))
        val dir = File(context.cacheDir, "picked")
        sweepStale(dir)
        // A new name per pick: a failed or racing pick never touches the file of another one.
        val file = File(dir, "${Ids.newId()}.${if (isGif) "gif" else "video"}")
        var keep = false
        try {
            copyLimited(uri, file, if (isGif) GifFrameSource.MAX_BYTES else MAX_VIDEO_BYTES)
            val frames: FrameSource = if (isGif) GifFrameSource.fromFile(file) else VideoFrameSource(file.path)
            return frames.use { source ->
                // A one-frame GIF is just a picture.
                if (isGif && (source as GifFrameSource).frameDurationsMs.size < 2) {
                    PickedMedia.Still(source.frameAt(0, PREVIEW_SIZE))
                } else {
                    PickedMedia.Animated(file, isGif, source.frameAt(0, PREVIEW_SIZE), source.durationMs).also { keep = true }
                }
            }
        } finally {
            if (!keep) file.delete()
        }
    }

    /** Copies left by a process that died before saving. */
    private fun sweepStale(dir: File) {
        val cutoff = System.currentTimeMillis() - STALE_PICK_MS
        dir.listFiles { f -> f.lastModified() < cutoff }?.forEach { it.delete() }
    }

    private fun copyLimited(uri: Uri, target: File, maxBytes: Long) {
        target.parentFile?.mkdirs()
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
        input.use { from ->
            target.outputStream().use { to ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = from.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw IOException("File too large")
                    to.write(buffer, 0, read)
                }
            }
        }
    }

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

private const val MAX_VIDEO_BYTES = 300L * 1024 * 1024
private const val PREVIEW_SIZE = 1024
private const val STALE_PICK_MS = 24 * 60 * 60 * 1000L

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PickerModule {
    @Binds
    abstract fun bindImageSource(impl: AndroidStickerImageSource): StickerImageSource
}
