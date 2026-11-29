package com.ikanasinn.stikerin.core.data.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.ikanasinn.stikerin.core.media.FrameSource
import com.ikanasinn.stikerin.core.media.GifFrameSource
import com.ikanasinn.stikerin.core.media.VideoFrameSource
import com.ikanasinn.stikerin.core.media.sampleTimes
import com.ikanasinn.stikerin.core.model.CropMath
import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.AnimatedFitResult
import com.ikanasinn.stikerin.core.webp.AnimatedSizeFitter
import com.ikanasinn.stikerin.core.webp.AnimatedStickerEncoder
import com.ikanasinn.stikerin.core.webp.FramePlan
import com.ikanasinn.stikerin.core.webp.FrameStream
import com.ikanasinn.stikerin.core.webp.StickerSpec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt

/** Opens the frames of an animated source file. */
fun interface FrameSourceFactory {
    fun open(source: StickerSource.Animated): FrameSource
}

class FileFrameSourceFactory @Inject constructor() : FrameSourceFactory {
    override fun open(source: StickerSource.Animated): FrameSource = when (source) {
        is StickerSource.Gif -> GifFrameSource.fromFile(File(source.path))
        is StickerSource.Video -> VideoFrameSource(source.path)
    }
}

/**
 * Renders animated stickers: every sampled frame of the trimmed clip is cropped to 512x512,
 * then drawn with the same layers and effect as a static sticker ([StickerRenderer.render]).
 * Frames are rendered one at a time while encoding, so memory does not grow with the clip.
 */
class AnimatedStickerRenderer @Inject constructor(
    private val renderer: StickerRenderer,
    private val sources: FrameSourceFactory,
    private val encoder: AnimatedStickerEncoder,
) {
    /** The source's length in milliseconds. */
    fun durationMs(source: StickerSource.Animated): Long = sources.open(source).use { it.durationMs }

    /** The first frame of the trim, cropped, without layers: the editor's base image. */
    fun firstFrame(source: StickerSource.Animated): Bitmap = sources.open(source).use { frames ->
        crop(frames.frameAt(source.trimStartMs, DECODE_SIZE), source.crop)
    }

    /** The first frame with [layers] and [effect]: for the tray icon. */
    fun renderFirstFrame(
        source: StickerSource.Animated,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): Bitmap = draw(firstFrame(source), layers, masked(layers, images), effect)

    /**
     * Encodes the trimmed clip under [maxBytes], dropping fps or length if needed.
     *
     * The fitter may encode several times. The clip is decoded and rendered once: the first
     * pass keeps every rendered frame in a [RenderedFrameCache] and later passes read from it
     * (when the cache cannot be written, e.g. a full disk, each pass renders live). Cancelling
     * the caller stops the work at the next frame.
     */
    suspend fun encode(
        source: StickerSource.Animated,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
        maxBytes: Int = StickerSpec.ANIMATED_MAX_BYTES,
    ): AnimatedFitResult {
        val context = currentCoroutineContext()
        return sources.open(source).use { frames ->
            val times = sampleTimes(source.trimStartMs, source.trimEndMs, source.fps, frames.durationMs)
            val render = renderFrame(source.crop, layers, images, effect)
            val cache = RenderedFrameCache.create(StickerRenderer.STICKER_SIZE, times.size)
            try {
                val stream = cachingStream(frames, times, render, cache, context)
                encoder.encode(times.size, source.fps, stream, maxBytes)
            } finally {
                cache?.close()
            }
        }
    }

    /**
     * Predicted file size at the first quality step, from a few frames spread over the clip.
     * Fast enough for a live estimate while trimming; cancelling the caller stops it.
     */
    suspend fun estimateBytes(
        source: StickerSource.Animated,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): Int {
        val context = currentCoroutineContext()
        return sources.open(source).use { frames ->
            val times = sampleTimes(source.trimStartMs, source.trimEndMs, source.fps, frames.durationMs)
            val step = maxOf(1, times.size / ESTIMATE_FRAMES)
            val indices = times.indices.filter { it % step == 0 }.take(ESTIMATE_FRAMES)
            val frameMs = 1000 / source.fps
            val plan = FramePlan(indices, List(indices.size) { frameMs })
            val render = renderFrame(source.crop, layers, images, effect)
            val stream = FrameStream { wanted, sink ->
                frames.forEachFrame(wanted.map { times[it] }, DECODE_SIZE) { _, frame ->
                    context.ensureActive()
                    sink(render(frame))
                }
            }
            val bytes = encoder.encodeOnce(plan, AnimatedSizeFitter.QUALITY_STEPS.first(), stream).size
            // Sampled frames differ more than neighbours do, so this errs on the large side.
            (bytes.toFloat() / indices.size * times.size).roundToInt()
        }
    }

    /** Crops a decoded frame and draws [layers] and [effect] on it. */
    private fun renderFrame(
        crop: CropState,
        layers: List<Layer>,
        images: Map<String, LayerImage>,
        effect: QualityEffect?,
    ): (Bitmap) -> Bitmap {
        val maskedImages = masked(layers, images)
        val visible = layers.filter { it !is Layer.Image || it.id in maskedImages }
        return { frame -> draw(crop(frame, crop), visible, maskedImages, effect) }
    }

    /**
     * The first request renders every frame of [times] once, stores them in [cache] and hands
     * over the requested ones; once every frame is stored, requests read from the cache.
     */
    private fun cachingStream(
        frames: FrameSource,
        times: List<Long>,
        render: (Bitmap) -> Bitmap,
        cache: RenderedFrameCache?,
        context: CoroutineContext,
    ): FrameStream {
        var caching = cache != null
        return FrameStream { indices, sink ->
            context.ensureActive()
            if (cache == null || !caching) {
                frames.forEachFrame(indices.map { times[it] }, DECODE_SIZE) { _, frame ->
                    context.ensureActive()
                    sink(render(frame))
                }
                return@FrameStream
            }
            if (cache.count == times.size) {
                indices.forEach { index ->
                    context.ensureActive()
                    sink(cache.read(index))
                }
                return@FrameStream
            }
            // First pass: render the whole clip, so later passes need no decoding.
            cache.clear()
            var next = 0
            frames.forEachFrame(times, DECODE_SIZE) { index, frame ->
                context.ensureActive()
                val rendered = render(frame)
                if (caching) {
                    caching = try {
                        if (cache.fits(rendered)) {
                            cache.append(rendered)
                            true
                        } else {
                            false
                        }
                    } catch (e: IOException) {
                        false
                    }
                }
                while (next < indices.size && indices[next] == index) {
                    sink(rendered)
                    next++
                }
            }
        }
    }

    private fun masked(layers: List<Layer>, images: Map<String, LayerImage>): Map<String, Bitmap> =
        layers.filterIsInstance<Layer.Image>().mapNotNull { layer -> images[layer.id]?.let { layer.id to it.masked() } }.toMap()

    private fun draw(base: Bitmap, layers: List<Layer>, images: Map<String, Bitmap>, effect: QualityEffect?): Bitmap =
        if (layers.isEmpty() && effect == null) base else renderer.render(base, layers.filter { it !is Layer.Image || it.id in images }, images, effect)

    companion object {
        /** Frames are decoded at up to this size, enough for a 512 crop zoomed in 2x. */
        const val DECODE_SIZE = 1024
        private const val ESTIMATE_FRAMES = 4

        /** [frame] placed in a 512x512 square as [crop] says; transparent where it does not reach. */
        fun crop(frame: Bitmap, crop: CropState, size: Int = StickerRenderer.STICKER_SIZE): Bitmap {
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val t = CropMath.transform(frame.width, frame.height, size.toFloat(), crop)
            val matrix = Matrix().apply {
                setScale(t.scale, t.scale)
                postTranslate(t.dx, t.dy)
            }
            Canvas(out).drawBitmap(frame, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            return out
        }
    }
}
