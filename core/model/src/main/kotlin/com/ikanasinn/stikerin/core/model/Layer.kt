package com.ikanasinn.stikerin.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface Layer {
    /** Stable id within a sticker (selection, reordering, file names of image layers). */
    val id: String

    /** Hidden layers stay in the sticker but are not drawn. */
    val hidden: Boolean

    /** Center of the layer in sticker pixels (0..512). */
    val x: Float
    val y: Float
    val scale: Float
    val rotationDeg: Float

    @Serializable
    @SerialName("text")
    data class Text(
        override val id: String,
        val text: String,
        val fontId: String,
        /** Font size in sticker pixels (the sticker is 512 px wide), before [scale]. */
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
        override val x: Float,
        override val y: Float,
        override val scale: Float,
        override val rotationDeg: Float,
        override val hidden: Boolean = false,
    ) : Layer

    @Serializable
    @SerialName("image")
    data class Image(
        override val id: String,
        /** Source image (longest side at most 512 px). */
        val path: String,
        /** Background-removal mask, same size as the image; null = keep everything. */
        val maskPath: String?,
        /** 0..1 */
        val opacity: Float,
        override val x: Float,
        override val y: Float,
        /** 1 = the image's own pixel size. */
        override val scale: Float,
        override val rotationDeg: Float,
        override val hidden: Boolean = false,
    ) : Layer
}

@Serializable
enum class TextAlign { START, CENTER, END }

@Serializable
data class Stroke(val colorArgb: Int, val widthPx: Float)

/** [blur] and offsets in sticker pixels. */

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
