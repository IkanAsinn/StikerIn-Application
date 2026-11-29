package com.ikanasinn.stikerin.core.effects

import com.ikanasinn.stikerin.core.model.QualityEffect

/** The ready-made looks in the Efek tab. [effect] null = original quality. */
enum class EffectPreset(val effect: QualityEffect?) {
    Original(null),
    Burik(QualityEffect(resolutionPx = 48, jpegQuality = 30, saturation = 0.2f, noise = 0.1f, keepTextSharp = false)),
    Pixel(QualityEffect(resolutionPx = 24, jpegQuality = 100, saturation = 0f, noise = 0f, keepTextSharp = false)),
    DeepFried(QualityEffect(resolutionPx = 160, jpegQuality = 5, saturation = 1.6f, noise = 0.35f, keepTextSharp = false)),
    ;

    companion object {
        /** Slider values when starting from "Asli". */
        val Neutral = QualityEffect(
            resolutionPx = QualityEffects.MAX_RESOLUTION,
            jpegQuality = QualityEffects.MAX_QUALITY,
            saturation = 0f,
            noise = 0f,
            keepTextSharp = false,
        )

        /** The preset [effect] matches (ignoring keepTextSharp), or null for custom slider values. */
        fun matching(effect: QualityEffect?): EffectPreset? {
            if (effect == null || QualityEffects.isIdentity(effect)) return Original
            return entries.firstOrNull { it.effect?.copy(keepTextSharp = effect.keepTextSharp) == effect }
        }
    }
}
