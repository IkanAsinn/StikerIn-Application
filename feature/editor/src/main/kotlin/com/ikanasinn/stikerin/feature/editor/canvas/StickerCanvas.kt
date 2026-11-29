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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.MaskBitmaps
import com.ikanasinn.stikerin.feature.editor.PreviewBackground
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import kotlin.math.max
import kotlin.math.min

/**
 * The sticker preview: [source] shown through [mask] over the chosen [background].
 * One finger paints (strokes are reported in mask pixels), two fingers zoom and pan.
 */
@Composable
fun StickerCanvas(
    source: Bitmap,
    mask: AlphaMask,
    maskRevision: Long,
    background: PreviewBackground,
    brushRadius: Float,
    enabled: Boolean,
    contentDescription: String,
    onStrokeStart: (MaskPoint) -> Unit,
    onStrokeMove: (MaskPoint) -> Unit,
    onStrokeEnd: () -> Unit,
    onStrokeCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = StikerinTheme.extraColors
    val outside = StikerinTheme.extraColors.checkerDark.copy(alpha = 0.35f)
    // Survive rotation; CanvasGeometry clamps a pan that no longer fits the new size.
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var pan by rememberSaveable(stateSaver = OffsetSaver) { mutableStateOf(Offset.Zero) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    val maskBitmap = remember(mask.width, mask.height) {
        Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ALPHA_8)
    }
    val paints = remember { CanvasPaints() }
    val current by rememberUpdatedState(Callbacks(enabled, onStrokeStart, onStrokeMove, onStrokeEnd, onStrokeCancel))
    val size = mask.width

    Canvas(
        modifier
            .clipToBounds()
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(size) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val geometry = CanvasGeometry(this.size.width.toFloat(), this.size.height.toFloat(), size, zoom, pan)
                    var drawing = current.enabled
                    var transforming = false
                    if (drawing) {
                        cursor = down.position
                        current.onStart(geometry.toMask(down.position))
                    }
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        if (pressed >= 2) {
                            if (drawing) {
                                drawing = false
                                cursor = null
                                current.onCancel()
                            }
                            transforming = true
                            val g = CanvasGeometry(this.size.width.toFloat(), this.size.height.toFloat(), size, zoom, pan)
                            val newZoom = (zoom * event.calculateZoom()).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val factor = newZoom / zoom
                            // Keep the point under the fingers fixed while zooming.
                            val fromCenter = centroid - g.center
                            val newPan = fromCenter - (fromCenter - g.pan) * factor + event.calculatePan()
                            zoom = newZoom
                            pan = g.clampPan(newPan, newZoom)
                        } else if (drawing && !transforming) {
                            val change = event.changes.first { it.pressed }
                            cursor = change.position
                            current.onMove(geometry.toMask(change.position))
                        }
                        event.changes.forEach { it.consume() }
                    }
                    if (drawing) current.onEnd()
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
        // Read the revision so every brush edit redraws, then refresh the ALPHA_8 view.
        if (maskRevision >= 0) MaskBitmaps.copyInto(mask, maskBitmap)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val rect = RectF(dst.left, dst.top, dst.right, dst.bottom)
            val layer = native.saveLayer(rect, null)
            native.drawBitmap(source, Rect(0, 0, source.width, source.height), rect, paints.image)
            native.drawBitmap(maskBitmap, Rect(0, 0, size, size), rect, paints.maskIn)
            native.restoreToCount(layer)
        }
        cursor?.let { position ->
            val radius = brushRadius * geometry.scale
            drawCircle(Color.Black.copy(alpha = 0.6f), radius, position, style = Stroke(width = 3.dp.toPx()))
            drawCircle(Color.White, radius, position, style = Stroke(width = 1.5.dp.toPx()))
        }
    }
}

private class Callbacks(
    val enabled: Boolean,
    val onStart: (MaskPoint) -> Unit,
    val onMove: (MaskPoint) -> Unit,
    val onEnd: () -> Unit,
    val onCancel: () -> Unit,
)

private class CanvasPaints {
    val image = Paint(Paint.FILTER_BITMAP_FLAG)
    val maskIn = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
}

/** Maps between screen pixels and mask pixels for the current zoom and pan. */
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

    /** Screen pixels per mask pixel. */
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
