package com.ikanasinn.stikerin.core.data.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.TextAlign
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * A text layer laid out once, ready to draw any number of times. Coordinates are the layer's
 * own: centered on (0, 0), in sticker pixels, before the layer's position/scale/rotation.
 */
class PreparedText internal constructor(
    /** Area covered by the text, its outline and background. */
    val bounds: RectF,
    private val drawer: (Canvas) -> Unit,
) {
    fun draw(canvas: Canvas) = drawer(canvas)
}

/** Lays out and draws [Layer.Text]: StaticLayout for straight text, text on arcs when curved. */
internal object TextPainter {
    fun prepare(layer: Layer.Text, typeface: Typeface): PreparedText {
        val text = if (layer.allCaps) layer.text.uppercase(Locale.ROOT) else layer.text
        val fill = textPaint(layer, typeface)
        val outline = layer.outline?.takeIf { it.widthPx > 0f }
        val stroke = outline?.let {
            TextPaint(fill).apply {
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                // The stroke is centered on the glyph edge; the fill covers the inner half.
                strokeWidth = it.widthPx * 2f
                color = it.colorArgb
            }
        }
        // The shadow belongs to the bottom-most pass only, or it would darken the fill.
        layer.shadow?.let { s ->
            (stroke ?: fill).setShadowLayer(max(s.blur, MIN_BLUR), s.dx, s.dy, s.colorArgb)
        }
        val content = if (abs(layer.curveDeg) >= MIN_CURVE_DEG) {
            curved(text, layer, fill, stroke)
        } else {
            straight(text, layer, fill, stroke)
        }
        val inset = (outline?.widthPx ?: 0f)
        val textBounds = RectF(content.bounds).apply { inset(-inset, -inset) }
        val background = layer.background
        val bounds = if (background != null) {
            RectF(textBounds).apply { inset(-background.paddingPx, -background.paddingPx) }
        } else {
            textBounds
        }
        val backgroundPaint = background?.let { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it.colorArgb } }
        return PreparedText(RectF(bounds)) { canvas ->
            if (background != null && backgroundPaint != null && text.isNotBlank()) {
                canvas.drawRoundRect(bounds, background.cornerPx, background.cornerPx, backgroundPaint)
            }
            content.draw(canvas)
        }
    }

    private class Content(val bounds: RectF, val draw: (Canvas) -> Unit)

    private fun textPaint(layer: Layer.Text, typeface: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = if (layer.bold) Typeface.create(typeface, Typeface.BOLD) else typeface
        // Fonts without a bold face get a synthetic one.
        isFakeBoldText = layer.bold && !this.typeface.isBold
        textSize = layer.sizeSp.coerceAtLeast(1f)
        letterSpacing = layer.letterSpacingEm
        color = layer.colorArgb
    }

    private fun straight(text: String, layer: Layer.Text, fill: TextPaint, stroke: TextPaint?): Content {
        // An empty layer still gets a size, so it stays selectable on the canvas.
        val measured = text.ifEmpty { " " }
        val width = measured.split('\n').maxOf { ceil(Layout.getDesiredWidth(it, fill)).toInt() }.coerceAtLeast(1)
        val alignment = when (layer.align) {
            TextAlign.START -> Layout.Alignment.ALIGN_NORMAL
            TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlign.END -> Layout.Alignment.ALIGN_OPPOSITE
        }
        fun build(paint: TextPaint) = StaticLayout.Builder.obtain(measured, 0, measured.length, paint, width)
            .setAlignment(alignment)
            .setLineSpacing(0f, layer.lineHeight.coerceIn(MIN_LINE_HEIGHT, MAX_LINE_HEIGHT))
            .setIncludePad(false)
            .build()
        val fillLayout = build(fill)
        val strokeLayout = stroke?.let(::build)
        val w = width.toFloat()
        val h = fillLayout.height.toFloat()
        val bounds = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
        return Content(bounds) { canvas ->
            if (text.isBlank()) return@Content
            canvas.save()
            canvas.translate(bounds.left, bounds.top)
            strokeLayout?.draw(canvas)
            fillLayout.draw(canvas)
            canvas.restore()
        }
    }

    /**
     * Each line is drawn along a circular arc. A positive curve bends up (∩), negative down (∪).
     * All lines share the circle's center, one line height apart, and span the same angle.
     */
    private fun curved(text: String, layer: Layer.Text, fill: TextPaint, stroke: TextPaint?): Content {
        val lines = text.ifEmpty { " " }.split('\n')
        val widths = lines.map { fill.measureText(it) }
        val maxWidth = widths.max().coerceAtLeast(1f)
        val sweep = (abs(layer.curveDeg).coerceAtMost(MAX_CURVE_DEG) * PI / 180.0).toFloat()
        val advance = fill.fontSpacing * layer.lineHeight.coerceIn(MIN_LINE_HEIGHT, MAX_LINE_HEIGHT)
        val up = layer.curveDeg > 0f
        // The innermost line must still be long enough for the widest line.
        val innermost = maxWidth / sweep
        val first = if (up) innermost + (lines.size - 1) * advance else innermost
        val metrics = fill.fontMetrics
        val ascent = -metrics.ascent
        val descent = metrics.descent

        val paths = lines.indices.map { i ->
            val r = if (up) first - i * advance else first + i * advance
            val sweepDeg = Math.toDegrees(sweep.toDouble()).toFloat()
            val oval = RectF(-r, -r, r, r)
            Path().apply {
                if (up) addArc(oval, 270f - sweepDeg / 2f, sweepDeg) else addArc(oval, 90f + sweepDeg / 2f, -sweepDeg)
            } to r
        }
        val offsets = lines.indices.map { i ->
            val arcLength = sweep * paths[i].second
            val free = (arcLength - widths[i]).coerceAtLeast(0f)
            when (layer.align) {
                TextAlign.START -> 0f
                TextAlign.CENTER -> free / 2f
                TextAlign.END -> free
            }
        }

        // Bounds: sample the arcs at the glyphs' outer and inner radius.
        val raw = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        paths.forEach { (_, r) ->
            val outer = if (up) r + ascent else r + descent
            val inner = if (up) r - descent else r - ascent
            for (step in 0..BOUNDS_SAMPLES) {
                val center = if (up) -PI / 2 else PI / 2
                val angle = center - sweep / 2.0 + sweep * step / BOUNDS_SAMPLES
                listOf(outer, inner.coerceAtLeast(0f)).forEach { radius ->
                    val x = (radius * cos(angle)).toFloat()
                    val y = (radius * sin(angle)).toFloat()
                    raw.union(x, y)
                }
            }
        }
        val dx = -raw.centerX()
        val dy = -raw.centerY()
        val bounds = RectF(raw).apply { offset(dx, dy) }
        return Content(bounds) { canvas ->
            if (text.isBlank()) return@Content
            canvas.save()
            canvas.translate(dx, dy)
            lines.forEachIndexed { i, line ->
                stroke?.let { canvas.drawTextOnPath(line, paths[i].first, offsets[i], 0f, it) }
                canvas.drawTextOnPath(line, paths[i].first, offsets[i], 0f, fill)
            }
            canvas.restore()
        }
    }

    private const val MIN_BLUR = 0.01f
    private const val MIN_CURVE_DEG = 1f
    private const val MAX_CURVE_DEG = 300f
    private const val MIN_LINE_HEIGHT = 0.5f
    private const val MAX_LINE_HEIGHT = 3f
    private const val BOUNDS_SAMPLES = 16
}
