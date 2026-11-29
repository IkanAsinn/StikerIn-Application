package com.ikanasinn.stikerin.core.webp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect

/**
 * Returns [source] scaled to a [size]x[size] ARGB bitmap. Non-square input is fitted
 * (centered, letterboxed with transparency) so nothing is cropped away here.
 */
internal fun Bitmap.toSquare(size: Int): Bitmap {
    if (width == size && height == size && config == Bitmap.Config.ARGB_8888) return this
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val scale = minOf(size.toFloat() / width, size.toFloat() / height)
    val w = (width * scale).toInt().coerceAtLeast(1)
    val h = (height * scale).toInt().coerceAtLeast(1)
    val left = (size - w) / 2
    val top = (size - h) / 2
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    Canvas(out).drawBitmap(this, null, Rect(left, top, left + w, top + h), paint)
    return out
}
