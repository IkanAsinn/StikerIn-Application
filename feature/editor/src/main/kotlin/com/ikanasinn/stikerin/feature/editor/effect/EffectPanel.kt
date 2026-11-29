package com.ikanasinn.stikerin.feature.editor.effect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.effects.EffectPreset
import com.ikanasinn.stikerin.core.effects.QualityEffects
import com.ikanasinn.stikerin.feature.editor.ChipRow
import com.ikanasinn.stikerin.feature.editor.EditorActions
import com.ikanasinn.stikerin.feature.editor.EditorUiState
import com.ikanasinn.stikerin.feature.editor.EffectEdit
import com.ikanasinn.stikerin.feature.editor.LabeledSlider
import com.ikanasinn.stikerin.feature.editor.R
import com.ikanasinn.stikerin.feature.editor.SectionLabel
import com.ikanasinn.stikerin.feature.editor.SwitchRow
import kotlin.math.roundToInt

@Composable
internal fun EffectPanel(state: EditorUiState, actions: EditorActions) {
    val effect = state.effect ?: EffectPreset.Neutral
    val enabled = state.canEdit
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(stringResource(R.string.editor_effect_presets))
        ChipRow(
            options = EffectPreset.entries.map { it to stringResource(presetLabel(it)) },
            selected = EffectPreset.matching(state.effect),
            onSelect = actions.onEffectPreset,
            enabled = enabled,
        )
        LabeledSlider(stringResource(R.string.editor_effect_resolution), stringResource(R.string.editor_value_px, effect.resolutionPx)) {
            Slider(
                value = effect.resolutionPx.toFloat(),
                onValueChange = { actions.onEffectEdit(EffectEdit.Resolution(it.roundToInt())) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = QualityEffects.MIN_RESOLUTION.toFloat()..QualityEffects.MAX_RESOLUTION.toFloat(),
                enabled = enabled,
            )
        }
        LabeledSlider(stringResource(R.string.editor_effect_quality), stringResource(R.string.editor_value_number, effect.jpegQuality)) {
            Slider(
                value = effect.jpegQuality.toFloat(),
                onValueChange = { actions.onEffectEdit(EffectEdit.JpegQuality(it.roundToInt())) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = QualityEffects.MIN_QUALITY.toFloat()..QualityEffects.MAX_QUALITY.toFloat(),
                enabled = enabled,
            )
        }
        LabeledSlider(stringResource(R.string.editor_effect_saturation), stringResource(R.string.editor_value_decimal, effect.saturation)) {
            Slider(
                value = effect.saturation,
                onValueChange = { actions.onEffectEdit(EffectEdit.Saturation(it)) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = QualityEffects.MIN_SATURATION..QualityEffects.MAX_SATURATION,
                enabled = enabled,
            )
        }
        LabeledSlider(stringResource(R.string.editor_effect_noise), stringResource(R.string.editor_value_percent, (effect.noise * 100).roundToInt())) {
            Slider(
                value = effect.noise,
                onValueChange = { actions.onEffectEdit(EffectEdit.Noise(it)) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = 0f..1f,
                enabled = enabled,
            )
        }
        SwitchRow(
            label = stringResource(R.string.editor_effect_keep_text),
            checked = state.effect?.keepTextSharp == true,
            onCheckedChange = { actions.onEffectEdit(EffectEdit.KeepTextSharp(it)) },
            enabled = enabled && state.effect != null,
            supporting = stringResource(R.string.editor_effect_keep_text_hint),
        )
    }
}

private fun presetLabel(preset: EffectPreset): Int = when (preset) {
    EffectPreset.Original -> R.string.editor_effect_original
    EffectPreset.Burik -> R.string.editor_effect_burik
    EffectPreset.Pixel -> R.string.editor_effect_pixel
    EffectPreset.DeepFried -> R.string.editor_effect_deep_fried
}
