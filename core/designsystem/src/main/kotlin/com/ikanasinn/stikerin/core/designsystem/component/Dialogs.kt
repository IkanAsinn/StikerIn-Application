package com.ikanasinn.stikerin.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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

/** Name + author form used to create or rename a pack. */
@Composable
fun PackInfoDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialAuthor: String,
    onConfirm: (name: String, author: String) -> Unit,
    onDismiss: () -> Unit,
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
