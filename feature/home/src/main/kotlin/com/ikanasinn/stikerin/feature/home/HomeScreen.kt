package com.ikanasinn.stikerin.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.ikanasinn.stikerin.core.designsystem.R as DesignR
import com.ikanasinn.stikerin.core.designsystem.component.PackInfoDialog
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.designsystem.component.checkerboard
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import java.io.File

private const val MIN_STICKERS = 3

@Composable
fun HomeScreen(
    onOpenPack: (String) -> Unit,
    onNewSticker: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshWhatsAppStatus() }
    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is HomeEvent.OpenPack -> onOpenPack(event.packId)
            }
        }
    }
    HomeContent(
        state = state,
        onOpenPack = onOpenPack,
        onNewSticker = onNewSticker,
        onOpenSettings = onOpenSettings,
        onCreatePack = viewModel::createPack,
    )
}

@Composable
internal fun HomeContent(
    state: HomeUiState,
    onOpenPack: (String) -> Unit,
    onNewSticker: () -> Unit,
    onOpenSettings: () -> Unit,
    onCreatePack: (name: String, author: String, animated: Boolean) -> Unit,
) {
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var createAnimated by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewSticker,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = MaterialTheme.shapes.medium,
                elevation = FloatingActionButtonDefaults.elevation(2.dp, 2.dp, 2.dp, 2.dp),
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.home_new_sticker), style = MaterialTheme.typography.labelLarge) },
            )
        },
    ) { padding ->
        when (state) {
            HomeUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.onBackground)
            }
            is HomeUiState.Success -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Header(onOpenSettings) }
                item { Banner() }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.home_packs_title),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showCreate = true }) {
                            Icon(Icons.Outlined.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.home_new_pack),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                }
                if (state.packs.isEmpty()) {
                    item { EmptyState(onCreate = { showCreate = true }) }
                } else {
                    item {
                        Text(
                            pluralStringResource(R.plurals.home_pack_count, state.packs.size, state.packs.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(state.packs, key = { it.id }) { pack ->
                        PackCard(pack, onClick = { onOpenPack(pack.id) })
                    }
                }
            }
        }
    }
    if (showCreate && state is HomeUiState.Success) {
        PackInfoDialog(
            title = stringResource(R.string.home_create_pack_title),
            confirmLabel = stringResource(R.string.home_create_pack_confirm),
            initialName = "",
            initialAuthor = state.defaultAuthor,
            onConfirm = { name, author ->
                showCreate = false
                onCreatePack(name, author, createAnimated)
            },
            onDismiss = { showCreate = false },
            animated = createAnimated,
            onAnimatedChange = { createAnimated = it },
        )
    }
}

@Composable
private fun Header(onOpenSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            // Same glyph as the launcher icon, so the app looks the same inside and out.
            Icon(
                painterResource(DesignR.drawable.ic_stikerin_mark),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.home_app_name),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.home_settings))
        }
    }
}

@Composable
private fun Banner() {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_banner_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.home_banner_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Pill(
                text = stringResource(R.string.home_banner_badge),
                background = MaterialTheme.colorScheme.surfaceVariant,
                content = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun PackCard(pack: PackItem, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pack.thumbnails.forEach { path ->
                    AsyncImage(
                        model = File(path),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(64.dp).clip(MaterialTheme.shapes.medium).checkerboard(8.dp),
                    )
                }
                repeat(4 - pack.thumbnails.size) {
                    Box(
                        Modifier.size(64.dp).clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        pack.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        packMeta(pack),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (pack.inWhatsApp) {
                    Pill(
                        text = stringResource(R.string.home_in_whatsapp),
                        background = StikerinTheme.extraColors.whatsAppBadge,
                        content = StikerinTheme.extraColors.onWhatsAppBadge,
                    )
                }
            }
        }
    }
}

@Composable
private fun packMeta(pack: PackItem): String = when {
    pack.stickerCount < MIN_STICKERS ->
        stringResource(R.string.home_pack_meta_needs_more, pack.stickerCount, MIN_STICKERS - pack.stickerCount)
    pack.isAnimated -> stringResource(R.string.home_pack_meta_animated, pack.stickerCount)
    else -> stringResource(R.string.home_pack_meta_static, pack.stickerCount)
}

@Composable
private fun Pill(text: String, background: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = content,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun EmptyState(onCreate: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.home_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            SecondaryButton(
                text = stringResource(R.string.home_new_pack),
                onClick = onCreate,
                icon = Icons.Outlined.Add,
            )
        }
    }
}
