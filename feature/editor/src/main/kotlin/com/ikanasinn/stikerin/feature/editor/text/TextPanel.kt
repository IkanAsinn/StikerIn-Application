package com.ikanasinn.stikerin.feature.editor.text

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.fonts.FontCategory
import com.ikanasinn.stikerin.core.fonts.FontInfo
import com.ikanasinn.stikerin.core.fonts.FontOrigin
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.TextAlign
import com.ikanasinn.stikerin.feature.editor.ChipRow
import com.ikanasinn.stikerin.feature.editor.ColorSwatches
import com.ikanasinn.stikerin.feature.editor.EditorActions
import com.ikanasinn.stikerin.feature.editor.EditorUiState
import com.ikanasinn.stikerin.feature.editor.EditorViewModel
import com.ikanasinn.stikerin.feature.editor.LabeledSlider
import com.ikanasinn.stikerin.feature.editor.R
import com.ikanasinn.stikerin.feature.editor.Segmented
import com.ikanasinn.stikerin.feature.editor.SwitchRow
import com.ikanasinn.stikerin.feature.editor.TextEdit
import com.ikanasinn.stikerin.feature.editor.TextSubTab
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.Typeface as ComposeTypeface

@Composable
internal fun TextPanel(state: EditorUiState, actions: EditorActions) {
    val defaultText = stringResource(R.string.editor_text_default)
    val layer = state.selectedText
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryButton(
            text = stringResource(R.string.editor_text_add),
            onClick = { actions.onAddText(defaultText) },
            enabled = state.canEdit,
            icon = Icons.Outlined.Add,
            modifier = Modifier.fillMaxWidth(),
        )
        if (layer == null) {
            Text(
                stringResource(R.string.editor_text_select_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        OutlinedTextField(
            value = layer.text,
            onValueChange = { actions.onTextEdit(TextEdit.Content(it)) },
            label = { Text(stringResource(R.string.editor_text_content)) },
            enabled = state.canEdit,
            // Leaving the field ends this typing session's undo step.
            modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) actions.onEditFinished() },
            maxLines = 4,
        )
        Segmented(
            options = listOf(
                TextSubTab.Font to stringResource(R.string.editor_text_sub_font),
                TextSubTab.Style to stringResource(R.string.editor_text_sub_style),
            ),
            selected = state.textSubTab,
            onSelect = actions.onTextSubTab,
        )
        when (state.textSubTab) {
            TextSubTab.Font -> FontPicker(state, layer, actions)
            TextSubTab.Style -> TextStyleControls(state, layer, actions)
        }
    }
}

@Composable
private fun FontPicker(state: EditorUiState, layer: Layer.Text, actions: EditorActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipRow(
            options = FontCategory.entries.map { it to stringResource(categoryLabel(it)) },
            selected = state.fontCategory,
            onSelect = actions.onFontCategory,
        )
        if (!state.fontDownloadsSupported && state.fontCategory != FontCategory.Mine) {
            Text(
                stringResource(R.string.editor_font_online_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val fonts = state.fonts.filter { it.category == state.fontCategory }
        if (state.fontCategory == FontCategory.Mine) {
            SecondaryButton(
                text = stringResource(R.string.editor_font_import),
                onClick = actions.onImportFont,
                enabled = state.canEdit,
                icon = Icons.Outlined.FileOpen,
                modifier = Modifier.fillMaxWidth(),
            )
            if (fonts.isEmpty()) {
                Text(
                    stringResource(R.string.editor_font_mine_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        fonts.forEach { font ->
            FontRow(
                font = font,
                selected = font.id == layer.fontId,
                downloading = font.id == state.downloadingFontId,
                enabled = state.canEdit && (state.downloadingFontId == null || font.available),
                actions = actions,
            )
        }
    }
}

@Composable
private fun FontRow(font: FontInfo, selected: Boolean, downloading: Boolean, enabled: Boolean, actions: EditorActions) {
    // Each font shows its name in itself; not-yet-downloaded fonts use the default face.
    val family = remember(font.id, font.available) {
        if (font.available) FontFamily(ComposeTypeface(actions.typeface(font.id))) else FontFamily.Default
    }
    val description = when {
        selected -> stringResource(R.string.editor_layer_selected, font.name)
        !font.available -> "${font.name}, ${stringResource(R.string.editor_font_download)}"
        else -> font.name
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton) { actions.onFont(font.id) }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            font.name,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = family),
            modifier = Modifier.weight(1f),
        )
        when {
            downloading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            selected -> Icon(Icons.Outlined.Check, contentDescription = null)
            !font.available && font.origin == FontOrigin.Google -> Icon(
                Icons.Outlined.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TextStyleControls(state: EditorUiState, layer: Layer.Text, actions: EditorActions) {
    val enabled = state.canEdit
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LabeledSlider(stringResource(R.string.editor_text_size), stringResource(R.string.editor_value_px, layer.sizeSp.roundToInt())) {
            Slider(
                value = layer.sizeSp,
                onValueChange = { actions.onTextEdit(TextEdit.Size(it)) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = EditorViewModel.MIN_TEXT_SIZE..EditorViewModel.MAX_TEXT_SIZE,
                enabled = enabled,
            )
        }
        LabeledSlider(
            stringResource(R.string.editor_text_letter_spacing),
            stringResource(R.string.editor_value_em, layer.letterSpacingEm),
        ) {
            Slider(
                value = layer.letterSpacingEm,
                onValueChange = { actions.onTextEdit(TextEdit.LetterSpacing(it)) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = EditorViewModel.MIN_LETTER_SPACING..EditorViewModel.MAX_LETTER_SPACING,
                enabled = enabled,
            )
        }
        LabeledSlider(stringResource(R.string.editor_text_line_height), stringResource(R.string.editor_value_times, layer.lineHeight)) {
            Slider(
                value = layer.lineHeight,
                onValueChange = { actions.onTextEdit(TextEdit.LineHeight(it)) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = EditorViewModel.MIN_LINE_HEIGHT..EditorViewModel.MAX_LINE_HEIGHT,
                enabled = enabled,
            )
        }
        LabeledSlider(stringResource(R.string.editor_text_curve), stringResource(R.string.editor_value_degrees, layer.curveDeg.roundToInt())) {
            Slider(
                value = layer.curveDeg,
                onValueChange = { actions.onTextEdit(TextEdit.Curve(it)) },
                onValueChangeFinished = actions.onEditFinished,
                valueRange = -EditorViewModel.MAX_CURVE..EditorViewModel.MAX_CURVE,
                enabled = enabled,
            )
        }
        Segmented(
            options = listOf(
                TextAlign.START to stringResource(R.string.editor_text_align_start),
                TextAlign.CENTER to stringResource(R.string.editor_text_align_center),
                TextAlign.END to stringResource(R.string.editor_text_align_end),
            ),
            selected = layer.align,
            onSelect = { actions.onTextEdit(TextEdit.Align(it)) },
            enabled = enabled,
        )
        SwitchRow(stringResource(R.string.editor_text_caps), layer.allCaps, { actions.onTextEdit(TextEdit.AllCaps(it)) }, enabled)
        SwitchRow(stringResource(R.string.editor_text_bold), layer.bold, { actions.onTextEdit(TextEdit.Bold(it)) }, enabled)
        ColorSwatches(stringResource(R.string.editor_text_color), layer.colorArgb, { actions.onTextEdit(TextEdit.Color(it)) }, enabled)

        SwitchRow(stringResource(R.string.editor_text_outline), layer.outline != null, { actions.onTextEdit(TextEdit.Outline(it)) }, enabled)
        layer.outline?.let { outline ->
            ColorSwatches(stringResource(R.string.editor_text_outline_color), outline.colorArgb, { actions.onTextEdit(TextEdit.OutlineColor(it)) }, enabled)
            LabeledSlider(
                stringResource(R.string.editor_text_outline_width),
                stringResource(R.string.editor_value_px, outline.widthPx.roundToInt()),
            ) {
                Slider(
                    value = outline.widthPx,
                    onValueChange = { actions.onTextEdit(TextEdit.OutlineWidth(it)) },
                    onValueChangeFinished = actions.onEditFinished,
                    valueRange = EditorViewModel.MIN_OUTLINE..EditorViewModel.MAX_OUTLINE,
                    enabled = enabled,
                )
            }
        }
        SwitchRow(stringResource(R.string.editor_text_shadow), layer.shadow != null, { actions.onTextEdit(TextEdit.Shadow(it)) }, enabled)
        SwitchRow(stringResource(R.string.editor_text_background), layer.background != null, { actions.onTextEdit(TextEdit.Background(it)) }, enabled)
        layer.background?.let { background ->
            ColorSwatches(
                stringResource(R.string.editor_text_background_color),
                background.colorArgb,
                { actions.onTextEdit(TextEdit.BackgroundColor(it)) },
                enabled,
            )
        }
    }
}

private fun categoryLabel(category: FontCategory): Int = when (category) {
    FontCategory.Sans -> R.string.editor_font_sans
    FontCategory.Serif -> R.string.editor_font_serif
    FontCategory.Display -> R.string.editor_font_display
    FontCategory.Handwriting -> R.string.editor_font_handwriting
    FontCategory.Mono -> R.string.editor_font_mono
    FontCategory.Mine -> R.string.editor_font_mine
}
