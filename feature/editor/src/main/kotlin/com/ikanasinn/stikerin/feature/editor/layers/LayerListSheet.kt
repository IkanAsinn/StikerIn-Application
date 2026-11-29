package com.ikanasinn.stikerin.feature.editor.layers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.feature.editor.EditorActions
import com.ikanasinn.stikerin.feature.editor.R
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The layer list, top layer first; drag the handle to reorder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LayerListSheet(
    layers: List<Layer>,
    selectedId: String?,
    enabled: Boolean,
    actions: EditorActions,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        LayerList(layers, selectedId, enabled, actions, onSelected = onDismiss)
    }
}

@Composable
internal fun LayerList(
    layers: List<Layer>,
    selectedId: String?,
    enabled: Boolean,
    actions: EditorActions,
    onSelected: () -> Unit = {},
) {
    Column(Modifier.padding(horizontal = 20.dp)) {
        Text(stringResource(R.string.editor_layers_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(if (layers.isEmpty()) R.string.editor_layers_empty else R.string.editor_layers_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
        )
    }
    // Shown top first, stored bottom first. Local order while dragging, reset when layers change.
    var order by remember(layers) { mutableStateOf(layers.reversed()) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = order.indexOfFirst { it.id == from.key }
        val toIndex = order.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) order = order.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        modifier = Modifier.heightIn(max = 420.dp),
    ) {
        items(order, key = { it.id }) { layer ->
            ReorderableItem(reorderState, key = layer.id) { isDragging ->
                val name = layerName(layer)
                val selected = layer.id == selectedId
                val description = if (selected) stringResource(R.string.editor_layer_selected, name) else name
                Surface(
                    color = if (selected || isDragging) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.small,
                    onClick = {
                        actions.onSelectLayer(layer.id)
                        onSelected()
                    },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
                ) {
                    Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {},
                            enabled = enabled,
                            modifier = Modifier.draggableHandle(
                                onDragStopped = {
                                    val bottomFirst = order.reversed().map { it.id }
                                    if (bottomFirst != layers.map { it.id }) actions.onReorderLayers(bottomFirst)
                                },
                            ),
                        ) {
                            Icon(Icons.Outlined.DragHandle, contentDescription = stringResource(R.string.editor_layers_hint))
                        }
                        Icon(
                            if (layer is Layer.Text) Icons.Outlined.TextFields else Icons.Outlined.Image,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (layer.hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        )
                        IconButton(onClick = { actions.onToggleLayerHidden(layer.id) }, enabled = enabled) {
                            Icon(
                                if (layer.hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(if (layer.hidden) R.string.editor_layer_show else R.string.editor_layer_hide),
                            )
                        }
                        IconButton(onClick = { actions.onDeleteLayer(layer.id) }, enabled = enabled) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.editor_layer_delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun layerName(layer: Layer): String = when (layer) {
    is Layer.Text -> if (layer.text.isBlank()) {
        stringResource(R.string.editor_layer_text_empty)
    } else {
        stringResource(R.string.editor_layer_text, layer.text.replace('\n', ' '))
    }
    is Layer.Image -> stringResource(R.string.editor_layer_image)
}
