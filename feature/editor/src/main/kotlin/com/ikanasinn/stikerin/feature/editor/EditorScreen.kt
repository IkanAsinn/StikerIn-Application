package com.ikanasinn.stikerin.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ikanasinn.stikerin.core.designsystem.component.ConfirmDialog
import com.ikanasinn.stikerin.core.designsystem.component.NavIcon
import com.ikanasinn.stikerin.core.designsystem.component.PrimaryButton
import com.ikanasinn.stikerin.core.designsystem.component.StikerinTopBar
import com.ikanasinn.stikerin.feature.editor.canvas.StickerCanvas
import com.ikanasinn.stikerin.feature.editor.mask.BrushMode
import com.ikanasinn.stikerin.feature.editor.mask.BrushSettings
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    onDone: () -> Unit,
    viewModel: EditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.let { editorErrorText(it) }

    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                EditorEvent.Saved, EditorEvent.Close -> onDone()
            }
        }
    }
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }
    BackHandler(onBack = viewModel::requestClose)

    EditorContent(
        state = state,
        snackbar = snackbar,
        actions = EditorActions(
            onClose = viewModel::requestClose,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onSave = viewModel::save,
            onAutoRemoveChange = viewModel::setAutoRemove,
            onRetryAuto = viewModel::retryAutoRemove,
            onBrushMode = viewModel::setBrushMode,
            onBrushRadius = viewModel::setBrushRadius,
            onBrushFeather = viewModel::setBrushFeather,
            onPreview = viewModel::setPreview,
            onStrokeStart = viewModel::strokeStart,
            onStrokeMove = viewModel::strokeMove,
            onStrokeEnd = viewModel::strokeEnd,
            onStrokeCancel = viewModel::strokeCancel,
        ),
    )

    if (state.confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.editor_discard_title),
            message = stringResource(R.string.editor_discard_message),
            confirmLabel = stringResource(R.string.editor_discard_confirm),
            onConfirm = viewModel::discardAndClose,
            onDismiss = viewModel::dismissDiscard,
        )
    }
}

internal class EditorActions(
    val onClose: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onAutoRemoveChange: (Boolean) -> Unit = {},
    val onRetryAuto: () -> Unit = {},
    val onBrushMode: (BrushMode) -> Unit = {},
    val onBrushRadius: (Float) -> Unit = {},
    val onBrushFeather: (Float) -> Unit = {},
    val onPreview: (PreviewBackground) -> Unit = {},
    val onStrokeStart: (MaskPoint) -> Unit = {},
    val onStrokeMove: (MaskPoint) -> Unit = {},
    val onStrokeEnd: () -> Unit = {},
    val onStrokeCancel: () -> Unit = {},
)

@Composable
internal fun EditorContent(state: EditorUiState, snackbar: SnackbarHostState, actions: EditorActions) {
    Scaffold(
        topBar = {
            StikerinTopBar(
                title = "",
                navIcon = NavIcon.Close,
                onNavClick = actions.onClose,
                actions = {
                    IconButton(onClick = actions.onUndo, enabled = state.canUndo && state.canEdit) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.editor_undo))
                    }
                    IconButton(onClick = actions.onRedo, enabled = state.canRedo && state.canEdit) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.editor_redo))
                    }
                    PrimaryButton(
                        text = stringResource(R.string.editor_save),
                        onClick = actions.onSave,
                        enabled = state.canSave,
                        modifier = Modifier.padding(start = 8.dp, end = 12.dp),
                    )
                },
            )
        },
        bottomBar = { EditorTabBar() },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.notFound || state.source == null || state.mask == null -> Text(
                    stringResource(R.string.editor_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        StickerCanvas(
                            source = state.source,
                            mask = state.mask,
                            maskRevision = state.maskRevision,
                            background = state.preview,
                            brushRadius = state.brush.radius,
                            enabled = state.canEdit,
                            contentDescription = stringResource(R.string.editor_canvas_description),
                            onStrokeStart = actions.onStrokeStart,
                            onStrokeMove = actions.onStrokeMove,
                            onStrokeEnd = actions.onStrokeEnd,
                            onStrokeCancel = actions.onStrokeCancel,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (state.saving || state.autoStatus == AutoRemoveStatus.Running) {
                            CircularProgressIndicator(Modifier.align(Alignment.Center))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    MaskPanel(state, actions)
                }
            }
        }
    }
}

@Composable
private fun MaskPanel(state: EditorUiState, actions: EditorActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp)
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AutoRemoveRow(state, actions)

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val modes = listOf(BrushMode.Erase to R.string.editor_brush_erase, BrushMode.Restore to R.string.editor_brush_restore)
            modes.forEachIndexed { index, (mode, label) ->
                SegmentedButton(
                    selected = state.brush.mode == mode,
                    onClick = { actions.onBrushMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, modes.size, MaterialTheme.shapes.small),
                    enabled = state.canEdit,
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                        activeBorderColor = MaterialTheme.colorScheme.primary,
                        inactiveBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                    icon = {},
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(label)) }
            }
        }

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

        Text(
            stringResource(R.string.editor_preview_background),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                PreviewBackground.Checker to R.string.editor_preview_checker,
                PreviewBackground.White to R.string.editor_preview_white,
                PreviewBackground.Black to R.string.editor_preview_black,
            ).forEach { (preview, label) ->
                FilterChip(
                    selected = state.preview == preview,
                    onClick = { actions.onPreview(preview) },
                    label = { Text(stringResource(label)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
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

@Composable
private fun LabeledSlider(label: String, value: String, slider: @Composable () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        slider()
    }
}

private enum class EditorTab(val label: Int, val icon: ImageVector, val available: Boolean) {
    Mask(R.string.editor_tab_mask, Icons.Outlined.AutoFixHigh, available = true),
    Text(R.string.editor_tab_text, Icons.Outlined.TextFields, available = false),
    Image(R.string.editor_tab_image, Icons.Outlined.Image, available = false),
    Effect(R.string.editor_tab_effect, Icons.Outlined.Tune, available = false),
    Animation(R.string.editor_tab_animation, Icons.Outlined.Movie, available = false),
}

/** The 5 editor tabs. Only Mask exists in this phase; the others arrive in later phases. */
@Composable
private fun EditorTabBar() {
    Column(Modifier.background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(Modifier.fillMaxWidth()) {
            EditorTab.entries.forEach { tab ->
                val label = stringResource(tab.label)
                val description = if (tab.available) label else stringResource(R.string.editor_tab_soon, label)
                val color = if (tab.available) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = tab == EditorTab.Mask,
                            enabled = tab.available,
                            role = Role.Tab,
                            onClick = {},
                        )
                        .semantics { contentDescription = description }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tab.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color)
                    if (tab == EditorTab.Mask) {
                        Box(
                            Modifier
                                .padding(top = 4.dp)
                                .size(width = 20.dp, height = 2.dp)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun editorErrorText(error: EditorError): String = when (error) {
    is EditorError.TooLarge ->
        stringResource(R.string.editor_error_too_large, (error.sizeBytes + 1023) / 1024, error.limitBytes / 1024)
    EditorError.SaveFailed -> stringResource(R.string.editor_error_save_failed)
    EditorError.NotFound -> stringResource(R.string.editor_error_not_found)
}
