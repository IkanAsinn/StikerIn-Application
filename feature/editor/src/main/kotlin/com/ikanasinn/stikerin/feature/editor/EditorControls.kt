package com.ikanasinn.stikerin.feature.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Small building blocks shared by the editor panels. */

@Composable
internal fun LabeledSlider(label: String, value: String, slider: @Composable () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        slider()
    }
}

@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    supporting: String? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
internal fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}

/** A horizontally scrolling row of [ChoiceChip]s. */
@Composable
internal fun <T> ChipRow(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, enabled: Boolean = true) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) -> ChoiceChip(label, value == selected, { onSelect(value) }, enabled) }
    }
}

@Composable
internal fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, enabled: Boolean = true) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size, MaterialTheme.shapes.small),
                enabled = enabled,
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary,
                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    activeBorderColor = MaterialTheme.colorScheme.primary,
                    inactiveBorderColor = MaterialTheme.colorScheme.outline,
                ),
                icon = {},
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(label) }
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Sticker colours (the user's content, so not limited to the UI palette). */
internal val StickerColors: List<Pair<Int, Int>> = listOf(
    0xFFFFFFFF.toInt() to R.string.editor_color_white,
    0xFF000000.toInt() to R.string.editor_color_black,
    0xFFE53935.toInt() to R.string.editor_color_red,
    0xFFFB8C00.toInt() to R.string.editor_color_orange,
    0xFFFDD835.toInt() to R.string.editor_color_yellow,
    0xFF43A047.toInt() to R.string.editor_color_green,
    0xFF00ACC1.toInt() to R.string.editor_color_cyan,
    0xFF1E88E5.toInt() to R.string.editor_color_blue,
    0xFF8E24AA.toInt() to R.string.editor_color_purple,
    0xFFF06292.toInt() to R.string.editor_color_pink,
)

@Composable
internal fun ColorSwatches(label: String, selected: Int?, onSelect: (Int) -> Unit, enabled: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionLabel(label)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            StickerColors.forEach { (argb, name) -> Swatch(argb, name, argb == selected, enabled) { onSelect(argb) } }
        }
    }
}

@Composable
private fun Swatch(argb: Int, @StringRes name: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(name)
    val description = if (selected) stringResource(R.string.editor_layer_selected, label) else label
    Box(
        Modifier
            .size(48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val ring = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
        Box(
            Modifier
                .size(36.dp)
                .border(BorderStroke(2.dp, ring), CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(Color(argb))
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), CircleShape),
        )
    }
}
