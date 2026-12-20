package com.ikanasinn.stikerin.feature.editor.mask

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.feature.editor.AutoRemoveStatus
import com.ikanasinn.stikerin.feature.editor.ChipRow
import com.ikanasinn.stikerin.feature.editor.EditorActions
import com.ikanasinn.stikerin.feature.editor.EditorUiState
import com.ikanasinn.stikerin.feature.editor.LabeledSlider
import com.ikanasinn.stikerin.feature.editor.PreviewBackground
import com.ikanasinn.stikerin.feature.editor.R
import com.ikanasinn.stikerin.feature.editor.SectionLabel
import com.ikanasinn.stikerin.feature.editor.Segmented
import com.ikanasinn.stikerin.feature.editor.SwitchRow
import kotlin.math.roundToInt

@Composable
internal fun MaskPanel(state: EditorUiState, actions: EditorActions) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AutoRemoveRow(state, actions)
        SwitchRow(
            label = stringResource(R.string.editor_auto_fit),
            checked = state.autoFit,
            onCheckedChange = actions.onAutoFitChange,
            enabled = state.canEdit && !state.isAnimated,
            supporting = stringResource(R.string.editor_auto_fit_hint),
        )
        BrushControls(state, actions)
        SectionLabel(stringResource(R.string.editor_preview_background))
        ChipRow(
            options = listOf(
                PreviewBackground.Checker to stringResource(R.string.editor_preview_checker),
                PreviewBackground.White to stringResource(R.string.editor_preview_white),
                PreviewBackground.Black to stringResource(R.string.editor_preview_black),
            ),
            selected = state.preview,
            onSelect = actions.onPreview,
        )
    }
}

/** Hapus/Pulihkan, size and feather; also used for image-layer masks. */
@Composable
internal fun BrushControls(state: EditorUiState, actions: EditorActions) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Segmented(
            options = listOf(
                BrushMode.Erase to stringResource(R.string.editor_brush_erase),
                BrushMode.Restore to stringResource(R.string.editor_brush_restore),
            ),
            selected = state.brush.mode,
            onSelect = actions.onBrushMode,
            enabled = state.canEdit,
        )
        LabeledSlider(
            label = stringResource(R.string.editor_brush_size),
            value = stringResource(R.string.editor_brush_size_value, state.brush.radius.roundToInt() * 2),
            slider = {
                Slider(
                    value = state.brush.radius,
                    onValueChange = actions.onBrushRadius,
                    valueRange = BrushSettings.MIN_RADIUS..BrushSettings.MAX_RADIUS,
                    enabled = state.canEdit,
                )
            },
        )
        LabeledSlider(
            label = stringResource(R.string.editor_brush_feather),
            value = stringResource(R.string.editor_brush_feather_value, (state.brush.feather * 100).roundToInt()),
            slider = {
                Slider(
                    value = state.brush.feather,
                    onValueChange = actions.onBrushFeather,
                    valueRange = 0f..1f,
                    enabled = state.canEdit,
                )
            },
        )
        SwitchRow(
            label = stringResource(R.string.editor_smart_edge),
            checked = state.brush.smartEdge,
            onCheckedChange = actions.onSmartEdge,
            enabled = state.canEdit,
            supporting = stringResource(R.string.editor_smart_edge_hint),
        )
        if (state.brush.smartEdge) {
            LabeledSlider(
                label = stringResource(R.string.editor_smart_tolerance),
                value = stringResource(R.string.editor_brush_feather_value, (state.brush.tolerance * 100).roundToInt()),
                slider = {
                    Slider(
                        value = state.brush.tolerance,
                        onValueChange = actions.onSmartTolerance,
                        valueRange = BrushSettings.MIN_TOLERANCE..BrushSettings.MAX_TOLERANCE,
                        enabled = state.canEdit,
                    )
                },
            )
        }
    }
}

@Composable
private fun AutoRemoveRow(state: EditorUiState, actions: EditorActions) {
    val label = stringResource(R.string.editor_auto_remove)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(
                autoStatusText(state.autoStatus),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.autoErrorDetail?.let { detail ->
                SelectionContainer {
                    Text(
                        stringResource(R.string.editor_auto_error_detail, detail),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.autoStatus == AutoRemoveStatus.Failed) {
                TextButton(onClick = actions.onRetryAuto, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.editor_auto_retry))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        if (state.autoBusy) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
        }
        Switch(
            checked = state.autoRemove,
            onCheckedChange = actions.onAutoRemoveChange,
            enabled = state.canToggleAuto,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun autoStatusText(status: AutoRemoveStatus): String = when (status) {
    AutoRemoveStatus.Idle -> stringResource(R.string.editor_auto_hint)
    AutoRemoveStatus.Checking -> stringResource(R.string.editor_auto_checking)
    is AutoRemoveStatus.Downloading -> status.progress?.let {
        stringResource(R.string.editor_auto_downloading_progress, (it * 100).roundToInt())
    } ?: stringResource(R.string.editor_auto_downloading)
    AutoRemoveStatus.Running -> stringResource(R.string.editor_auto_running)
    AutoRemoveStatus.Unsupported -> stringResource(R.string.editor_auto_unsupported)
    AutoRemoveStatus.Failed -> stringResource(R.string.editor_auto_failed)
}
