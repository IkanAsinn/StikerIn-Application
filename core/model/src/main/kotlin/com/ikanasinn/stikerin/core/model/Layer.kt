package com.ikanasinn.stikerin.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface Layer {
    @Serializable
    @SerialName("text")
    data class Text(
        val text: String,
        val fontId: String,
        val sizeSp: Float,
        val colorArgb: Int,
        val bold: Boolean,
        val allCaps: Boolean,
        val align: TextAlign,
        val letterSpacingEm: Float,
        /** Line height as a multiple of the font size. */
        val lineHeight: Float,
        /** 0 = straight. */
        val curveDeg: Float,
        val outline: Stroke?,
        val shadow: Shadow?,
        val background: TextBackground?,
        val x: Float,
        val y: Float,
        val scale: Float,
        val rotationDeg: Float,
    ) : Layer

    @Serializable
    @SerialName("image")
    data class Image(
        val path: String,
        val maskPath: String?,
        val opacity: Float,
        val x: Float,
        val y: Float,
        val scale: Float,
        val rotationDeg: Float,
    ) : Layer
}

@Serializable
enum class TextAlign { START, CENTER, END }

@Serializable
data class Stroke(val colorArgb: Int, val widthPx: Float)

@Serializable
data class Shadow(val colorArgb: Int, val dx: Float, val dy: Float, val blur: Float)

@Serializable
data class TextBackground(val colorArgb: Int, val cornerPx: Float, val paddingPx: Float)

@Serializable
data class QualityEffect(
    /** 16–512, scaled back up to 512 afterwards. */
    val resolutionPx: Int,
    /** 1–100. */
    val jpegQuality: Int,
    /** -1..2 */
    val saturation: Float,
    /** 0..1 */
    val noise: Float,
    val keepTextSharp: Boolean,
)
