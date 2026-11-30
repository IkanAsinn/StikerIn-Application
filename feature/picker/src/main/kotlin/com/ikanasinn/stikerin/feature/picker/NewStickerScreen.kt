package com.ikanasinn.stikerin.feature.picker

import com.ikanasinn.stikerin.core.model.CropMath
import android.graphics.Matrix
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ikanasinn.stikerin.core.designsystem.component.EmojiSelector
import com.ikanasinn.stikerin.core.designsystem.component.NavIcon
import com.ikanasinn.stikerin.core.designsystem.component.PackInfoDialog
import com.ikanasinn.stikerin.core.designsystem.component.PrimaryButton
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.designsystem.component.StikerinTopBar
import com.ikanasinn.stikerin.core.designsystem.component.checkerboard

@Composable
fun NewStickerScreen(
    onClose: () -> Unit,
    onSaved: (packId: String, stickerId: String) -> Unit,
    viewModel: NewStickerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val packChoices by viewModel.packChoices.collectAsStateWithLifecycle()
    val defaultAuthor by viewModel.defaultAuthor.collectAsStateWithLifecycle()
    var showChooser by rememberSaveable { mutableStateOf(false) }
    var showCreatePack by rememberSaveable { mutableStateOf(false) }
    var pickerLaunched by rememberSaveable { mutableStateOf(viewModel.hasSource) }

    val currentState by rememberUpdatedState(state)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.onImagePicked(uri) else if (currentState.image == null) onClose()
    }
    val launchPicker = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }
    LaunchedEffect(Unit) {
        if (!pickerLaunched) {
            pickerLaunched = true
            launchPicker()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is NewStickerEvent.Saved -> onSaved(event.packId, event.stickerId)
                NewStickerEvent.ChoosePack -> showChooser = true
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            StikerinTopBar(
                title = stringResource(R.string.picker_title),
                navIcon = NavIcon.Close,
                onNavClick = onClose,
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    PrimaryButton(
                        text = stringResource(R.string.picker_save),
                        onClick = viewModel::save,
                        enabled = state.canSave,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CropViewport(
                state = state,
                onGesture = viewModel::onGesture,
            )
            Text(
                stringResource(R.string.picker_crop_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.isAnimated) {
                Text(
                    stringResource(R.string.picker_animated_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    stringResource(R.string.picker_fit),
                    onClick = viewModel::fit,
                    enabled = state.image != null,
                    icon = Icons.Outlined.FitScreen,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    stringResource(R.string.picker_fill),
                    onClick = viewModel::fill,
                    enabled = state.image != null,
                    icon = Icons.Outlined.CropFree,
                    modifier = Modifier.weight(1f),
                )
            }
            SecondaryButton(
                stringResource(R.string.picker_change_photo),
                onClick = launchPicker,
                enabled = !state.saving,
                icon = Icons.Outlined.PhotoLibrary,
                modifier = Modifier.fillMaxWidth(),
            )
            state.error?.let { error ->
                Text(
                    errorText(error, state.isAnimated),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            EmojiSelector(
                emojis = state.emojis,
                onChange = viewModel::setEmojis,
                hint = stringResource(R.string.new_sticker_emoji_hint, NewStickerViewModel.DEFAULT_EMOJI),
            )
        }
    }

    if (showChooser) {
        PackChooserSheet(
            packs = packChoices,
            onPick = { showChooser = false; viewModel.saveTo(it) },
            onCreateNew = { showChooser = false; showCreatePack = true },
            onDismiss = { showChooser = false },
        )
    }
    if (showCreatePack) {
        PackInfoDialog(
            title = stringResource(R.string.picker_new_pack_title),
            confirmLabel = stringResource(R.string.picker_new_pack_confirm),
            initialName = "",
            initialAuthor = defaultAuthor,
            onConfirm = { name, author -> showCreatePack = false; viewModel.createPackAndSave(name, author) },
            onDismiss = { showCreatePack = false },
        )
    }
}

@Composable
private fun CropViewport(
    state: NewStickerUiState,
    onGesture: (Float, Float, Float, Float, Float) -> Unit,
) {
    val description = stringResource(R.string.picker_crop_area)
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .checkerboard(16.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val image = state.image
        if (image != null) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val w = size.width.toFloat()
                            onGesture(
                                (centroid.x - w / 2f) / w,
                                (centroid.y - size.height / 2f) / w,
                                pan.x / w,
                                pan.y / w,
                                zoom,
                            )
                        }
                    },
            ) {
                val t = CropMath.transform(image.width, image.height, size.width, state.crop)
                val matrix = Matrix().apply {
                    setScale(t.scale, t.scale)
                    postTranslate(t.dx, t.dy)
                }
                drawIntoCanvas { it.nativeCanvas.drawBitmap(image, matrix, paint) }
            }
        } else if (state.loading) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurface)
        }
        if (state.saving) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun errorText(error: NewStickerError, animated: Boolean): String = when (error) {
    NewStickerError.Decode -> stringResource(R.string.picker_error_decode)
    NewStickerError.PackFull -> stringResource(R.string.picker_error_pack_full)
    NewStickerError.PackMissing -> stringResource(R.string.picker_error_pack_missing)
    NewStickerError.WrongPackType -> stringResource(
        if (animated) R.string.picker_error_wrong_type_animated else R.string.picker_error_wrong_type,
    )
    NewStickerError.SaveFailed -> stringResource(R.string.picker_error_save_failed)
    is NewStickerError.TooLarge ->
        stringResource(R.string.picker_error_too_large, (error.sizeBytes + 1023) / 1024, error.limitBytes / 1024)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PackChooserSheet(
    packs: List<PackChoice>,
    onPick: (String) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Text(
            stringResource(R.string.picker_choose_pack_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.picker_new_pack), style = MaterialTheme.typography.titleSmall) },
                    leadingContent = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.heightIn(min = 56.dp).clickableRow(onCreateNew),
                )
            }
            items(packs, key = { it.id }) { pack ->
                ListItem(
                    headlineContent = { Text(pack.name, style = MaterialTheme.typography.titleSmall) },
                    supportingContent = {
                        Text(
                            stringResource(R.string.picker_pack_count, pack.stickerCount, 30),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.heightIn(min = 56.dp).clickableRow { onPick(pack.id) },
                )
            }
        }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))
