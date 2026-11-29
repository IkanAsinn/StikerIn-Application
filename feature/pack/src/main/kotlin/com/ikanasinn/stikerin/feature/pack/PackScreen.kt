package com.ikanasinn.stikerin.feature.pack

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.ikanasinn.stikerin.core.designsystem.component.ConfirmDialog
import com.ikanasinn.stikerin.core.designsystem.component.PackInfoDialog
import com.ikanasinn.stikerin.core.designsystem.component.StikerinTopBar
import com.ikanasinn.stikerin.core.designsystem.component.WhatsAppButton
import com.ikanasinn.stikerin.core.designsystem.component.checkerboard
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerPack
import com.ikanasinn.stikerin.core.whatsapp.PackIssue
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import java.io.File

@Composable
fun PackScreen(
    onBack: () -> Unit,
    onAddSticker: (packId: String) -> Unit,
    onEditSticker: (stickerId: String) -> Unit,
    viewModel: PackViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var issues by remember { mutableStateOf<List<PackIssue>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onWhatsAppResult(it.resultCode, it.data)
    }
    val messages = packMessages()
    val rejectedFormat = stringResource(R.string.pack_msg_rejected)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshWhatsAppStatus() }
    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is PackEvent.LaunchWhatsApp -> try {
                    launcher.launch(event.intent)
                } catch (_: ActivityNotFoundException) {
                    viewModel.onLaunchFailed()
                }
                is PackEvent.Message -> snackbar.showSnackbar(messages.getValue(event.message))
                is PackEvent.Rejected -> snackbar.showSnackbar(rejectedFormat.format(event.reason))
                is PackEvent.Issues -> issues = event.issues
                PackEvent.Deleted -> onBack()
            }
        }
    }

    PackContent(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        onAddSticker = { onAddSticker(viewModel.packId) },
        onEditSticker = onEditSticker,
        onRename = viewModel::updateInfo,
        onDeletePack = viewModel::deletePack,
        onDeleteSticker = viewModel::deleteSticker,
        onEmojisChange = viewModel::updateEmojis,
        onSetTray = viewModel::setTrayIcon,
        onReorder = viewModel::reorder,
        onAddToWhatsApp = viewModel::addToWhatsApp,
    )

    issues?.let { list ->
        AlertDialog(
            onDismissRequest = { issues = null },
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.pack_issues_title), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    list.forEach {
                        Text(stringResource(R.string.pack_issue_item, issueText(it)), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { issues = null }) {
                    Text(stringResource(R.string.pack_issues_ok), style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }
}

@Composable
private fun packMessages(): Map<PackMessage, String> = mapOf(
    PackMessage.Added to stringResource(R.string.pack_msg_added),
    PackMessage.NotAdded to stringResource(R.string.pack_msg_not_added),
    PackMessage.NotInstalled to stringResource(R.string.pack_msg_not_installed),
    PackMessage.AlreadyInWhatsApp to stringResource(R.string.pack_msg_updated),
    PackMessage.TraySet to stringResource(R.string.pack_msg_tray_set),
    PackMessage.TrayFailed to stringResource(R.string.pack_msg_tray_failed),
    PackMessage.LaunchFailed to stringResource(R.string.pack_msg_launch_failed),
)

@Composable
internal fun PackContent(
    state: PackUiState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onAddSticker: () -> Unit,
    onEditSticker: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDeletePack: () -> Unit,
    onDeleteSticker: (String) -> Unit,
    onEmojisChange: (String, List<String>) -> Unit,
    onSetTray: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
    onAddToWhatsApp: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var showRename by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showTrayPicker by rememberSaveable { mutableStateOf(false) }
    var openStickerId by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            StikerinTopBar(
                title = stringResource(R.string.pack_title),
                onNavClick = onBack,
                actions = {
                    if (state is PackUiState.Success) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Outlined.MoreVert, stringResource(R.string.pack_more))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.pack_rename)) },
                                    onClick = { menuOpen = false; showRename = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.pack_tray_change)) },
                                    onClick = { menuOpen = false; showTrayPicker = true },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(R.string.pack_delete), color = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = { menuOpen = false; showDelete = true },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (state is PackUiState.Success) {
                BottomActions(
                    inWhatsApp = state.inWhatsApp,
                    busy = state.isBusy,
                    onAddToWhatsApp = onAddToWhatsApp,
                )
            }
        },
    ) { padding ->
        when (state) {
            PackUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.onBackground)
            }
            PackUiState.NotFound -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                Text(stringResource(R.string.pack_not_found), style = MaterialTheme.typography.bodyLarge)
            }
            is PackUiState.Success -> StickerGrid(
                state = state,
                modifier = Modifier.padding(padding),
                onTrayClick = { showTrayPicker = true },
                onStickerClick = { openStickerId = it },
                onAddSticker = onAddSticker,
                onReorder = onReorder,
            )
        }
    }

    val success = state as? PackUiState.Success ?: return
    if (showRename) {
        PackInfoDialog(
            title = stringResource(R.string.pack_rename),
            confirmLabel = stringResource(R.string.pack_rename_confirm),
            initialName = success.pack.name,
            initialAuthor = success.pack.author,
            onConfirm = { name, author -> showRename = false; onRename(name, author) },
            onDismiss = { showRename = false },
        )
    }
    if (showDelete) {
        ConfirmDialog(
            title = stringResource(R.string.pack_delete_title),
            message = stringResource(R.string.pack_delete_message, success.pack.name),
            confirmLabel = stringResource(R.string.pack_delete),
            onConfirm = { showDelete = false; onDeletePack() },
            onDismiss = { showDelete = false },
        )
    }
    if (showTrayPicker) {
        TrayPickerSheet(
            stickers = success.stickers,
            onPick = { showTrayPicker = false; onSetTray(it) },
            onDismiss = { showTrayPicker = false },
        )
    }
    openStickerId?.let { id ->
        val index = success.stickers.indexOfFirst { it.id == id }
        if (index < 0) {
            openStickerId = null
        } else {
            StickerSheet(
                sticker = success.stickers[index],
                number = index + 1,
                onEmojisChange = { onEmojisChange(id, it) },
                onEdit = { openStickerId = null; onEditSticker(id) },
                onSetTray = { openStickerId = null; onSetTray(id) },
                onDelete = { openStickerId = null; onDeleteSticker(id) },
                onDismiss = { openStickerId = null },
            )
        }
    }
}

@Composable
private fun StickerGrid(
    state: PackUiState.Success,
    modifier: Modifier,
    onTrayClick: () -> Unit,
    onStickerClick: (String) -> Unit,
    onAddSticker: () -> Unit,
    onReorder: (List<String>) -> Unit,
) {
    // Local order while dragging; reset whenever the stored list changes.
    var order by remember(state.stickers) { mutableStateOf(state.stickers) }
    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
        val fromIndex = order.indexOfFirst { it.id == from.key }
        val toIndex = order.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            order = order.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = gridState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
            PackHeader(state.pack, state.stickers.size, onTrayClick)
        }
        items(order, key = { it.id }) { sticker ->
            ReorderableItem(reorderState, key = sticker.id) { isDragging ->
                val number = order.indexOf(sticker) + 1
                val description = stringResource(
                    R.string.pack_sticker_description,
                    number,
                    sticker.emojis.joinToString(" "),
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = if (isDragging) 6.dp else 0.dp,
                    modifier = Modifier
                        .aspectRatio(1f)
                        .longPressDraggableHandle(
                            onDragStopped = {
                                val ids = order.map { it.id }
                                if (ids != state.stickers.map { it.id }) onReorder(ids)
                            },
                        )
                        .semantics { contentDescription = description },
                    onClick = { onStickerClick(sticker.id) },
                ) {
                    StickerImage(sticker, Modifier.fillMaxSize().checkerboard(8.dp).padding(6.dp))
                }
            }
        }
        if (state.canAddMore) {
            item(key = "add") { AddTile(onAddSticker) }
        }
    }
}

@Composable
private fun PackHeader(pack: StickerPack, count: Int, onTrayClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                Surface(
                    onClick = onTrayClick,
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.size(64.dp),
                ) {
                    val tray = pack.trayIconPath
                    if (tray != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(File(tray))
                                .memoryCacheKey("$tray#${pack.version}")
                                .build(),
                            contentDescription = stringResource(R.string.pack_tray_change),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().checkerboard(6.dp).padding(6.dp),
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Icon(Icons.Outlined.Add, stringResource(R.string.pack_tray_change))
                        }
                    }
                }
                Text(
                    stringResource(R.string.pack_tray),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 6.dp, y = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(pack.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(
                        R.string.pack_meta,
                        pack.author,
                        stringResource(if (pack.isAnimated) R.string.pack_type_animated else R.string.pack_type_static),
                        pack.version,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { count / PackUiState.MAX_STICKERS.toFloat() },
                modifier = Modifier.weight(1f).height(6.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.pack_progress, count, PackUiState.MAX_STICKERS),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .border(BorderStroke(1.5.dp, outline.copy(alpha = 0.5f)), MaterialTheme.shapes.small),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Add, contentDescription = null)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.pack_add_sticker), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun StickerImage(sticker: Sticker, modifier: Modifier = Modifier) {
    AsyncImage(
        model = sticker.renderedPath?.let(::File),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

@Composable
private fun BottomActions(inWhatsApp: Boolean, busy: Boolean, onAddToWhatsApp: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Column(
                Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.pack_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                WhatsAppButton(
                    text = stringResource(
                        if (inWhatsApp) R.string.pack_update_in_whatsapp else R.string.pack_add_to_whatsapp,
                    ),
                    onClick = onAddToWhatsApp,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
