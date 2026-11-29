package com.ikanasinn.stikerin.feature.editor.canvas

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.data.render.LayerPainter
import com.ikanasinn.stikerin.core.data.render.MaskedImages
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.MaskBitmaps
import com.ikanasinn.stikerin.feature.editor.EditorImage
import com.ikanasinn.stikerin.feature.editor.PreviewBackground
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import kotlin.math.max
import kotlin.math.min

/** What one finger does on the canvas. Two fingers always zoom/pan the canvas unless a layer is grabbed. */
enum class CanvasMode {
    /** Paint the mask (Mask tab, or an image layer's mask). */
    Brush,

    /** Grab, move, pinch and rotate layers (Teks and Gambar tabs). */
    Layers,

    /** Look only (Efek tab). */
    View,
}

/** Everything the canvas draws. */
class CanvasContent(
    val source: Bitmap,
    val mask: AlphaMask,
    val maskRevision: Long,
    val layers: List<Layer>,
    val images: Map<String, EditorImage>,
    /** The image layer whose mask is being painted (its pixels change without a new instance). */
    val liveImageId: String?,
    val selectedLayer: Layer?,
    val selectedBounds: LocalRect?,
    /** When set (an effect is on), drawn instead of the live composition. */
    val effectPreview: Bitmap?,
    val painter: LayerPainter,
)

class CanvasCallbacks(
    val onStrokeStart: (MaskPoint) -> Unit = {},
    val onStrokeMove: (MaskPoint) -> Unit = {},
    val onStrokeEnd: () -> Unit = {},
    val onStrokeCancel: () -> Unit = {},
    /** Returns true when a layer was grabbed at the point. */
    val onLayerGestureStart: (MaskPoint) -> Boolean = { false },
    val onLayerTransform: (dx: Float, dy: Float, zoom: Float, rotationDeg: Float) -> Unit = { _, _, _, _ -> },
    val onLayerGestureEnd: () -> Unit = {},
)

/**
 * The sticker preview over the chosen [background]. Points are reported in sticker pixels.
 * Layers are drawn with the same [LayerPainter] as the final render.
 */
@Composable
fun StickerCanvas(
    content: CanvasContent,
    background: PreviewBackground,
    mode: CanvasMode,
    brushRadius: Float,
    enabled: Boolean,
    contentDescription: String,
    callbacks: CanvasCallbacks,
    modifier: Modifier = Modifier,
) {
    val extra = StikerinTheme.extraColors
    val outside = StikerinTheme.extraColors.checkerDark.copy(alpha = 0.35f)
    val selectionColor = StikerinTheme.extraColors.checkerDark
    // Survive rotation; CanvasGeometry clamps a pan that no longer fits the new size.
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var pan by rememberSaveable(stateSaver = OffsetSaver) { mutableStateOf(Offset.Zero) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    val mask = content.mask
    val maskBitmap = remember(mask.width, mask.height) {
        Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ALPHA_8)
    }
    val paints = remember { CanvasPaints() }
    val maskedImages = remember { MaskedImageCache() }
    val current by rememberUpdatedState(GestureState(enabled, mode, callbacks))
    val size = mask.width

    Canvas(
        modifier
            .clipToBounds()
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(size) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = current
                    val geometry = CanvasGeometry(this.size.width.toFloat(), this.size.height.toFloat(), size, zoom, pan)
                    var drawing = start.enabled && start.mode == CanvasMode.Brush
                    val grabbed = start.enabled && start.mode == CanvasMode.Layers &&
                        start.callbacks.onLayerGestureStart(geometry.toMask(down.position))
                    var transforming = false
                    if (drawing) {
                        cursor = down.position
                        start.callbacks.onStrokeStart(geometry.toMask(down.position))
                    }
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        when {
                            grabbed -> {
                                // Pan in sticker pixels; zoom and rotation apply to the layer.
                                val move = event.calculatePan() / geometry.scale
                                start.callbacks.onLayerTransform(move.x, move.y, event.calculateZoom(), event.calculateRotation())
                            }
                            pressed >= 2 -> {
                                if (drawing) {
                                    drawing = false
                                    cursor = null
                                    start.callbacks.onStrokeCancel()
                                }
                                transforming = true
                                zoomCanvas(event, this.size, size, zoom, pan) { z, p ->
                                    zoom = z
                                    pan = p
                                }
                            }
                            drawing && !transforming -> {
                                val change = event.changes.first { it.pressed }
                                cursor = change.position
                                start.callbacks.onStrokeMove(geometry.toMask(change.position))
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                    if (drawing) start.callbacks.onStrokeEnd()
                    if (grabbed) start.callbacks.onLayerGestureEnd()
                    cursor = null
                }
            },
    ) {
        val geometry = CanvasGeometry(this.size.width, this.size.height, size, zoom, pan)
        val dst = geometry.stickerRect()
        drawRect(outside)
        // Background inside the sticker square only, so its edges stay visible.
        clipRect(dst.left, dst.top, dst.right, dst.bottom) {
            when (background) {
                PreviewBackground.Checker -> drawChecker(extra.checkerLight, extra.checkerDark, dst)
                PreviewBackground.White -> drawRect(Color.White)
                PreviewBackground.Black -> drawRect(Color.Black)
            }
        }
        val rect = RectF(dst.left, dst.top, dst.right, dst.bottom)
        val preview = content.effectPreview
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            if (preview != null) {
                native.drawBitmap(preview, null, rect, paints.image)
                return@drawIntoCanvas
            }
            // Read the revision so every brush edit redraws, then refresh the ALPHA_8 view.
            if (content.maskRevision >= 0) MaskBitmaps.copyInto(mask, maskBitmap)
            val layer = native.saveLayer(rect, null)
            native.drawBitmap(content.source, Rect(0, 0, content.source.width, content.source.height), rect, paints.image)
            native.drawBitmap(maskBitmap, Rect(0, 0, size, size), rect, paints.maskIn)
            native.restoreToCount(layer)

            val save = native.save()
            native.clipRect(rect)
            native.translate(dst.left, dst.top)
            native.scale(geometry.scale, geometry.scale)
            content.layers.forEach { l ->
                val image = (l as? Layer.Image)?.let { content.images[it.id] }?.let {
                    maskedImages.get(l.id, it, live = l.id == content.liveImageId, content.maskRevision)
                }
                content.painter.draw(native, l, image)
            }
            native.restoreToCount(save)
        }
        val selected = content.selectedLayer
        val bounds = content.selectedBounds
        if (mode != CanvasMode.View && selected != null && bounds != null && !selected.hidden) {
            val corners = LayerGeometry.corners(selected, bounds).map {
                Offset(dst.left + it.x * geometry.scale, dst.top + it.y * geometry.scale)
            }
            val path = Path().apply {
                moveTo(corners[0].x, corners[0].y)
                corners.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(path, Color.White, style = Stroke(width = 3.dp.toPx()))
            drawPath(path, selectionColor, style = Stroke(width = 1.5.dp.toPx()))
        }
        cursor?.let { position ->
            val radius = brushRadius * geometry.scale
            drawCircle(Color.Black.copy(alpha = 0.6f), radius, position, style = Stroke(width = 3.dp.toPx()))
            drawCircle(Color.White, radius, position, style = Stroke(width = 1.5.dp.toPx()))
        }
    }
}

/** Two-finger zoom/pan of the canvas, keeping the point under the fingers fixed. */
private fun zoomCanvas(
    event: PointerEvent,
    canvasSize: IntSize,
    stickerSize: Int,
    zoom: Float,
    pan: Offset,
    update: (Float, Offset) -> Unit,
) {
    val g = CanvasGeometry(canvasSize.width.toFloat(), canvasSize.height.toFloat(), stickerSize, zoom, pan)
    val newZoom = (zoom * event.calculateZoom()).coerceIn(MIN_ZOOM, MAX_ZOOM)
    val centroid = event.calculateCentroid(useCurrent = true)
    val factor = newZoom / zoom
    val fromCenter = centroid - g.center
    val newPan = fromCenter - (fromCenter - g.pan) * factor + event.calculatePan()
    update(newZoom, g.clampPan(newPan, newZoom))
}

private class GestureState(val enabled: Boolean, val mode: CanvasMode, val callbacks: CanvasCallbacks)

private class CanvasPaints {
    val image = Paint(Paint.FILTER_BITMAP_FLAG)
    val maskIn = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
}

/**
 * Image layers with their mask applied, recomputed only when the image or (for a live mask) its
 * pixels change. A mask that is not being painted gets the same edge refinement as the saved
 * sticker; while painting, the raw mask is shown so the brush feels direct and stays fast.
 */
private class MaskedImageCache {
    private class Entry(val image: EditorImage, val live: Boolean, val revision: Long, val bitmap: Bitmap)

    private val entries = mutableMapOf<String, Entry>()

    fun get(id: String, image: EditorImage, live: Boolean, revision: Long): Bitmap {
        val mask = image.mask ?: return image.bitmap
        val cached = entries[id]
        if (cached != null && cached.image === image && cached.live == live && (!live || cached.revision == revision)) {
            return cached.bitmap
        }
        val bitmap = when {
            mask.width != image.bitmap.width || mask.height != image.bitmap.height -> image.bitmap
            live -> MaskBitmaps.applyMask(image.bitmap, mask)
            else -> MaskedImages.apply(image.bitmap, mask)
        }
        entries[id] = Entry(image, live, revision, bitmap)
        return bitmap
    }
}

/** Maps between screen pixels and sticker pixels for the current zoom and pan. */
internal class CanvasGeometry(
    private val width: Float,
    private val height: Float,
    private val maskSize: Int,
    private val zoom: Float,
    pan: Offset,
) {
    val center = Offset(width / 2f, height / 2f)

    /** The requested pan, clamped to this canvas size (it may come from before a rotation). */
    val pan: Offset = clampPan(pan, zoom)

    /** Screen pixels per sticker pixel. */
    val scale: Float = min(width, height) * FIT / maskSize * zoom

    fun stickerRect(): androidx.compose.ui.geometry.Rect {
        val half = maskSize * scale / 2f
        val c = center + pan
        return androidx.compose.ui.geometry.Rect(c.x - half, c.y - half, c.x + half, c.y + half)
    }

    fun toMask(screen: Offset): MaskPoint {
        val local = (screen - center - pan) / scale
        return MaskPoint(local.x + maskSize / 2f, local.y + maskSize / 2f)
    }

    /** Keeps at least part of the sticker on screen. */
    fun clampPan(pan: Offset, newZoom: Float): Offset {
        val half = min(width, height) * FIT * newZoom / 2f
        val maxX = max(0f, half)
        val maxY = max(0f, half)
        return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
    }

    private companion object {
        /** The sticker square fills this share of the canvas at zoom 1. */
        const val FIT = 0.92f
    }
}

private fun DrawScope.drawChecker(light: Color, dark: Color, rect: androidx.compose.ui.geometry.Rect) {
    val cell = 10.dp.toPx()
    drawRect(light)
    // Only cells that are on screen, so zooming in stays cheap.
    val left = max(rect.left, 0f)
    val top = max(rect.top, 0f)
    val right = min(rect.right, size.width)
    val bottom = min(rect.bottom, size.height)
    var row = ((top - rect.top) / cell).toInt()
    var y = rect.top + row * cell
    while (y < bottom) {
        val firstCol = ((left - rect.left) / cell).toInt()
        var col = firstCol
        var x = rect.left + col * cell
        while (x < right) {
            if ((row + col) % 2 == 1) drawRect(dark, Offset(x, y), Size(cell, cell))
            col++
            x += cell
        }
        row++
        y += cell
    }
}

private val OffsetSaver = listSaver<Offset, Float>(
    save = { listOf(it.x, it.y) },
    restore = { Offset(it[0], it[1]) },
)

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 6f
