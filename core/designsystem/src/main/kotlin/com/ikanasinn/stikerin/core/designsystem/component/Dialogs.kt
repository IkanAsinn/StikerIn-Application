package com.ikanasinn.stikerin.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.R

const val MAX_PACK_TEXT_LENGTH = 128

/**
 * Name + author form used to create or rename a pack. With a non-null [animated], it also
 * offers the pack type (static or animated), which cannot change later.
 */
@Composable
fun PackInfoDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialAuthor: String,
    onConfirm: (name: String, author: String) -> Unit,
    onDismiss: () -> Unit,
    animated: Boolean? = null,
    onAnimatedChange: (Boolean) -> Unit = {},
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var author by rememberSaveable { mutableStateOf(initialAuthor) }
    val nameError = fieldError(name)
    val authorError = fieldError(author)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StikerinTextField(name, { name = it }, stringResource(R.string.ds_pack_name_label), nameError)
                StikerinTextField(author, { author = it }, stringResource(R.string.ds_pack_author_label), authorError)
                if (animated != null) PackTypeChoice(animated, onAnimatedChange)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), author.trim()) },
                enabled = nameError == null && authorError == null,
            ) { Text(confirmLabel, style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ds_cancel), style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

@Composable
private fun PackTypeChoice(animated: Boolean, onChange: (Boolean) -> Unit) {
    val options = listOf(false to stringResource(R.string.ds_pack_type_static), true to stringResource(R.string.ds_pack_type_animated))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = value == animated,
                    onClick = { onChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size, MaterialTheme.shapes.small),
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
        Text(
            stringResource(R.string.ds_pack_type_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun fieldError(value: String): String? = when {
    value.isBlank() -> stringResource(R.string.ds_field_required)
    value.trim().length > MAX_PACK_TEXT_LENGTH -> stringResource(R.string.ds_field_too_long, MAX_PACK_TEXT_LENGTH)
    else -> null
}

@Composable
fun StikerinTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: String? = null,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null && value.isNotEmpty(),
        supportingText = if (error != null && value.isNotEmpty()) ({ Text(error) }) else null,
        shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            focusedLabelColor = MaterialTheme.colorScheme.onSurface,
            cursorColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ds_cancel), style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}
