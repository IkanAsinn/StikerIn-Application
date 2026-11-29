package com.ikanasinn.stikerin.feature.pack

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.component.ConfirmDialog
import com.ikanasinn.stikerin.core.designsystem.component.EmojiSelector
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.designsystem.component.checkerboard
import com.ikanasinn.stikerin.core.model.Sticker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerSheet(
    sticker: Sticker,
    number: Int,
    onEmojisChange: (List<String>) -> Unit,
    onEdit: () -> Unit,
    onSetTray: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var emojis by remember(sticker.id) { mutableStateOf(sticker.emojis) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.pack_sticker_sheet_title, number), style = MaterialTheme.typography.titleMedium)
            Box(
                Modifier
                    .size(200.dp)
                    .align(Alignment.CenterHorizontally)
                    .clip(MaterialTheme.shapes.medium)
                    .checkerboard(),
            ) {
                StickerImage(sticker, Modifier.fillMaxSize())
            }
            EmojiSelector(
                emojis = emojis,
                onChange = { updated ->
                    // A sticker always keeps at least one emoji.
                    if (updated.isNotEmpty()) {
                        emojis = updated
                        onEmojisChange(updated)
                    }
                },
            )
            SecondaryButton(
                text = stringResource(R.string.pack_sticker_edit),
                onClick = onEdit,
                icon = Icons.Outlined.Edit,
                modifier = Modifier.fillMaxWidth(),
            )
            SecondaryButton(
                text = stringResource(R.string.pack_sticker_set_tray),
                onClick = onSetTray,
                icon = Icons.Outlined.Image,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Text(
                    stringResource(R.string.pack_sticker_delete),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.pack_sticker_delete_title),
            message = stringResource(R.string.pack_sticker_delete_message),
            confirmLabel = stringResource(R.string.pack_sticker_delete),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrayPickerSheet(
    stickers: List<Sticker>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.pack_tray_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.pack_tray_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(stickers, key = { it.id }) { sticker ->
                Surface(
                    onClick = { onPick(sticker.id) },
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.aspectRatio(1f),
                ) {
                    StickerImage(sticker, Modifier.fillMaxSize().checkerboard(6.dp).padding(4.dp))
                }
            }
        }
    }
}
