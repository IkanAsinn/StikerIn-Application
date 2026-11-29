package com.ikanasinn.stikerin.feature.editor.image

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.designsystem.component.checkerboard
import com.ikanasinn.stikerin.feature.editor.EditorActions
import com.ikanasinn.stikerin.feature.editor.EditorUiState
import com.ikanasinn.stikerin.feature.editor.LabeledSlider
import com.ikanasinn.stikerin.feature.editor.R
import com.ikanasinn.stikerin.feature.editor.StickerChoice
import com.ikanasinn.stikerin.feature.editor.SwitchRow
import com.ikanasinn.stikerin.feature.editor.mask.BrushControls
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun ImagePanel(state: EditorUiState, actions: EditorActions) {
    var showStickers by rememberSaveable { mutableStateOf(false) }
    val layer = state.selectedImage
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(
                text = stringResource(R.string.editor_image_gallery),
                onClick = actions.onPickImage,
                enabled = state.canEdit,
                icon = Icons.Outlined.PhotoLibrary,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = stringResource(R.string.editor_image_sticker),
                onClick = { showStickers = true },
                enabled = state.canEdit,
                icon = Icons.Outlined.Style,
                modifier = Modifier.weight(1f),
            )
        }
        if (layer == null) {
            Text(
                stringResource(R.string.editor_image_select_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val transparency = 1f - layer.opacity
        LabeledSlider(
            stringResource(R.string.editor_image_transparency),
            stringResource(R.string.editor_value_percent, (transparency * 100).roundToInt()),
        ) {
            Slider(
                value = transparency,
                onValueChange = { actions.onImageOpacity(1f - it) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = 0f..0.9f,
                enabled = state.canEdit,
            )
        }
        val hasMask = state.images[layer.id]?.mask != null
        if (state.layerAutoBusy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.editor_image_removing), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    text = stringResource(R.string.editor_image_remove_bg),
                    onClick = actions.onRemoveImageBackground,
                    enabled = state.canEdit && state.segmentationSupported,
                    icon = Icons.Outlined.AutoFixHigh,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    text = stringResource(R.string.editor_image_restore_bg),
                    onClick = actions.onRestoreImageBackground,
                    enabled = state.canEdit && hasMask,
                    icon = Icons.Outlined.Restore,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (!state.segmentationSupported) {
            Text(
                stringResource(R.string.editor_image_bg_unsupported),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SwitchRow(
            label = stringResource(R.string.editor_image_edit_mask),
            checked = state.imageMaskEditing,
            onCheckedChange = actions.onImageMaskEditing,
            enabled = state.canEdit,
            supporting = stringResource(R.string.editor_image_edit_mask_hint),
        )
        if (state.imageMaskEditing) BrushControls(state, actions)
    }

    if (showStickers) {
        StickerPickerSheet(
            choices = state.stickerChoices,
            onPick = {
                showStickers = false
                actions.onPickSticker(it)
            },
            onDismiss = { showStickers = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StickerPickerSheet(choices: List<StickerChoice>, onPick: (StickerChoice) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Text(
            stringResource(R.string.editor_sticker_sheet_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        if (choices.isEmpty()) {
            Text(
                stringResource(R.string.editor_sticker_sheet_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
            return@ModalBottomSheet
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(max = 420.dp),
        ) {
            items(choices, key = { it.id }) { choice ->
                val description = stringResource(R.string.editor_sticker_choice, choice.packName)
                Surface(
                    onClick = { onPick(choice) },
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.aspectRatio(1f).semantics { contentDescription = description },
                ) {
                    AsyncImage(
                        model = File(choice.renderedPath),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().checkerboard(),
                    )
                }
            }
        }
    }
}
