package com.ikanasinn.stikerin.feature.editor

import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.ikanasinn.stikerin.core.data.render.LayerPainter
import com.ikanasinn.stikerin.core.designsystem.component.ConfirmDialog
import com.ikanasinn.stikerin.core.designsystem.component.NavIcon
import com.ikanasinn.stikerin.core.designsystem.component.PrimaryButton
import com.ikanasinn.stikerin.core.designsystem.component.StikerinTopBar
import com.ikanasinn.stikerin.core.effects.EffectPreset
import com.ikanasinn.stikerin.core.fonts.FontCategory
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.feature.editor.animation.AnimationPanel
import com.ikanasinn.stikerin.feature.editor.canvas.CanvasCallbacks
import com.ikanasinn.stikerin.feature.editor.canvas.CanvasContent
import com.ikanasinn.stikerin.feature.editor.canvas.CanvasMode
import com.ikanasinn.stikerin.feature.editor.canvas.LocalRect
import com.ikanasinn.stikerin.feature.editor.canvas.StickerCanvas
import com.ikanasinn.stikerin.feature.editor.effect.EffectPanel
import com.ikanasinn.stikerin.feature.editor.image.ImagePanel
import com.ikanasinn.stikerin.feature.editor.layers.LayerListSheet
import com.ikanasinn.stikerin.feature.editor.mask.BrushMode
import com.ikanasinn.stikerin.feature.editor.mask.MaskPanel
import com.ikanasinn.stikerin.feature.editor.text.TextPanel

@Composable
fun EditorScreen(
    onDone: () -> Unit,
    viewModel: EditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.let { editorErrorText(it) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::addImageFromUri)
    }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importFont)
    }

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
        painter = viewModel.painter,
        layerBounds = viewModel::layerBounds,
        actions = EditorActions(
            onClose = viewModel::requestClose,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onSave = viewModel::save,
            onTab = viewModel::selectTab,
            onAutoRemoveChange = viewModel::setAutoRemove,
            onAutoFitChange = viewModel::setAutoFit,
            onRetryAuto = viewModel::retryAutoRemove,
            onBrushMode = viewModel::setBrushMode,
            onBrushRadius = viewModel::setBrushRadius,
            onBrushFeather = viewModel::setBrushFeather,
            onSmartEdge = viewModel::setSmartEdge,
            onSmartTolerance = viewModel::setSmartTolerance,
            onPreview = viewModel::setPreview,
            canvas = CanvasCallbacks(
                onStrokeStart = viewModel::strokeStart,
                onStrokeMove = viewModel::strokeMove,
                onStrokeEnd = viewModel::strokeEnd,
                onStrokeCancel = viewModel::strokeCancel,
                onLayerGestureStart = viewModel::layerGestureStart,
                onLayerTransform = viewModel::layerGestureTransform,
                onLayerGestureEnd = viewModel::layerGestureEnd,
            ),
            onSelectLayer = viewModel::selectLayer,
            onToggleLayerHidden = viewModel::toggleLayerHidden,
            onDeleteLayer = viewModel::deleteLayer,
            onReorderLayers = viewModel::reorderLayers,
            onAddText = viewModel::addTextLayer,
            onTextEdit = viewModel::editText,
            onEditFinished = viewModel::endEdit,
            onTextSubTab = viewModel::selectTextSubTab,
            onFontCategory = viewModel::selectFontCategory,
            onFont = viewModel::selectFont,
            // Many file managers label fonts as octet-stream; the content is checked on import.
            onImportFont = { pickFont.launch(FONT_MIME_TYPES) },
            typeface = viewModel::typeface,
            onPickImage = {
                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onPickSticker = viewModel::addImageFromSticker,
            onImageOpacity = viewModel::setImageOpacity,
            onImageMaskEditing = viewModel::setImageMaskEditing,
            onRemoveImageBackground = viewModel::removeImageBackground,
            onRestoreImageBackground = viewModel::restoreImageBackground,
            onEffectPreset = viewModel::setEffectPreset,
            onEffectEdit = viewModel::editEffect,
            onAnimationEdit = viewModel::editAnimation,
            onTogglePlayback = viewModel::togglePlayback,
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

private val FONT_MIME_TYPES = arrayOf(
    "font/ttf",
    "font/otf",
    "font/sfnt",
    "application/x-font-ttf",
    "application/x-font-otf",
    "application/font-sfnt",
    "application/vnd.ms-opentype",
    "application/octet-stream",
)

internal class EditorActions(
    val onClose: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onTab: (EditorTab) -> Unit = {},
    val onAutoRemoveChange: (Boolean) -> Unit = {},
    val onAutoFitChange: (Boolean) -> Unit = {},
    val onRetryAuto: () -> Unit = {},
    val onBrushMode: (BrushMode) -> Unit = {},
    val onBrushRadius: (Float) -> Unit = {},
    val onBrushFeather: (Float) -> Unit = {},
    val onSmartEdge: (Boolean) -> Unit = {},
    val onSmartTolerance: (Float) -> Unit = {},
    val onPreview: (PreviewBackground) -> Unit = {},
    val canvas: CanvasCallbacks = CanvasCallbacks(),
    val onSelectLayer: (String) -> Unit = {},
    val onToggleLayerHidden: (String) -> Unit = {},
    val onDeleteLayer: (String) -> Unit = {},
    val onReorderLayers: (List<String>) -> Unit = {},
    val onAddText: (String) -> Unit = {},
    val onTextEdit: (TextEdit) -> Unit = {},
    /** A slider drag or a typing session ended: the next change is a new undo step. */
    val onEditFinished: () -> Unit = {},
    val onTextSubTab: (TextSubTab) -> Unit = {},
    val onFontCategory: (FontCategory) -> Unit = {},
    val onFont: (String) -> Unit = {},
    val onImportFont: () -> Unit = {},
    val typeface: (String) -> Typeface = { Typeface.DEFAULT },
    val onPickImage: () -> Unit = {},
    val onPickSticker: (StickerChoice) -> Unit = {},
    val onImageOpacity: (Float) -> Unit = {},
    val onImageMaskEditing: (Boolean) -> Unit = {},
    val onRemoveImageBackground: () -> Unit = {},
    val onRestoreImageBackground: () -> Unit = {},
    val onEffectPreset: (EffectPreset) -> Unit = {},
    val onEffectEdit: (EffectEdit) -> Unit = {},
    val onAnimationEdit: (AnimationEdit) -> Unit = {},
    val onTogglePlayback: () -> Unit = {},
)

@Composable
internal fun EditorContent(
    state: EditorUiState,
    snackbar: SnackbarHostState,
    painter: LayerPainter,
    layerBounds: (Layer) -> LocalRect,
    actions: EditorActions,
) {
    var showLayers by rememberSaveable { mutableStateOf(false) }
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
        bottomBar = { EditorTabBar(state.tab, state::isTabEnabled, actions.onTab) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val source = state.source
            val mask = state.mask
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.notFound || source == null || mask == null -> Text(
                    stringResource(R.string.editor_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        val mode = when {
                            state.brushActive -> CanvasMode.Brush
                            state.tab == EditorTab.Text || state.tab == EditorTab.Image -> CanvasMode.Layers
                            else -> CanvasMode.View
                        }
                        val selected = state.selectedLayer
                        StickerCanvas(
                            content = CanvasContent(
                                // While the clip plays, its frames replace the first frame.
                                source = state.playbackFrame ?: source,
                                mask = mask,
                                maskRevision = state.maskRevision,
                                layers = state.layers,
                                images = state.images,
                                liveImageId = state.liveImageId,
                                selectedLayer = selected,
                                selectedBounds = selected?.let(layerBounds),
                                effectPreview = state.effectPreview?.takeIf { state.effect != null && state.playbackFrame == null },
                                painter = painter,
                            ),
                            background = state.preview,
                            mode = mode,
                            brushRadius = state.brush.radius,
                            enabled = state.canEdit,
                            contentDescription = stringResource(
                                when (mode) {
                                    CanvasMode.Brush -> R.string.editor_canvas_description
                                    CanvasMode.Layers -> R.string.editor_canvas_layers_description
                                    CanvasMode.View -> R.string.editor_canvas_view_description
                                },
                            ),
                            callbacks = actions.canvas,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (state.saving || state.autoStatus == AutoRemoveStatus.Running || state.layerAutoBusy) {
                            CircularProgressIndicator(Modifier.align(Alignment.Center))
                        }
                        FilledTonalIconButton(
                            onClick = { showLayers = true },
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                        ) {
                            Icon(Icons.Outlined.Layers, contentDescription = stringResource(R.string.editor_layers))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                            .background(MaterialTheme.colorScheme.surface)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        when (state.tab) {
                            EditorTab.Mask -> MaskPanel(state, actions)
                            EditorTab.Text -> TextPanel(state, actions)
                            EditorTab.Image -> ImagePanel(state, actions)
                            EditorTab.Effect -> EffectPanel(state, actions)
                            EditorTab.Animation -> AnimationPanel(state, actions)
                        }
                    }
                }
            }
        }
    }
    if (showLayers) {
        LayerListSheet(
            layers = state.layers,
            selectedId = state.selectedLayerId,
            enabled = state.canEdit,
            actions = actions,
            onDismiss = { showLayers = false },
        )
    }
}

private fun EditorTab.label(): Int = when (this) {
    EditorTab.Mask -> R.string.editor_tab_mask
    EditorTab.Text -> R.string.editor_tab_text
    EditorTab.Image -> R.string.editor_tab_image
    EditorTab.Effect -> R.string.editor_tab_effect
    EditorTab.Animation -> R.string.editor_tab_animation
}

private fun EditorTab.icon(): ImageVector = when (this) {
    EditorTab.Mask -> Icons.Outlined.AutoFixHigh
    EditorTab.Text -> Icons.Outlined.TextFields
    EditorTab.Image -> Icons.Outlined.Image
    EditorTab.Effect -> Icons.Outlined.Tune
    EditorTab.Animation -> Icons.Outlined.Movie
}

/** The 5 editor tabs; Mask is off for animated stickers, Animasi for static ones. */
@Composable
private fun EditorTabBar(selected: EditorTab, isEnabled: (EditorTab) -> Boolean, onSelect: (EditorTab) -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(Modifier.fillMaxWidth()) {
            EditorTab.entries.forEach { tab ->
                val label = stringResource(tab.label())
                val available = isEnabled(tab)
                val description = if (available) {
                    label
                } else {
                    stringResource(if (tab == EditorTab.Mask) R.string.editor_tab_mask_animated else R.string.editor_tab_animation_static, label)
                }
                val color = if (available) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = tab == selected,
                            enabled = available,
                            role = Role.Tab,
                            onClick = { onSelect(tab) },
                        )
                        .semantics { contentDescription = description }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tab.icon(), contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color)
                    Box(
                        Modifier
                            .padding(top = 4.dp)
                            .size(width = 20.dp, height = 2.dp)
                            .background(if (tab == selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent),
                    )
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
    EditorError.ImageLoadFailed -> stringResource(R.string.editor_error_image_load)
    EditorError.LayerAutoRemoveFailed -> stringResource(R.string.editor_error_layer_auto)
    EditorError.FontDownloadFailed -> stringResource(R.string.editor_error_font_download)
    EditorError.FontImportInvalid -> stringResource(R.string.editor_error_font_invalid)
    EditorError.FontImportFailed -> stringResource(R.string.editor_error_font_import)
}
