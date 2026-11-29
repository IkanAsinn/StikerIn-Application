package com.ikanasinn.stikerin.feature.editor.animation

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.StickerSpec
import com.ikanasinn.stikerin.feature.editor.AnimationEdit
import com.ikanasinn.stikerin.feature.editor.EditorActions
import com.ikanasinn.stikerin.feature.editor.EditorUiState
import com.ikanasinn.stikerin.feature.editor.R
import com.ikanasinn.stikerin.feature.editor.SectionLabel
import com.ikanasinn.stikerin.feature.editor.Segmented
import kotlin.math.roundToLong

@Composable
internal fun AnimationPanel(state: EditorUiState, actions: EditorActions) {
    val timing = state.timing ?: return
    val animation = state.animation ?: return
    val enabled = state.canEdit
    val total = animation.durationMs.toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(stringResource(R.string.editor_anim_trim))
        if (animation.thumbnails.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
            ) {
                animation.thumbnails.forEach { thumb ->
                    Image(
                        thumb.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).aspectRatio(1f, matchHeightConstraintsFirst = true),
                    )
                }
            }
        }
        val trimDescription = stringResource(
            R.string.editor_anim_trim_description,
            seconds(timing.trimStartMs),
            seconds(timing.trimEndMs),
        )
        RangeSlider(
            value = timing.trimStartMs.toFloat()..timing.trimEndMs.toFloat(),
            onValueChange = { range ->
                actions.onAnimationEdit(AnimationEdit.Trim(range.start.roundToLong(), range.endInclusive.roundToLong()))
            },
            onValueChangeFinished = actions.onEditFinished,
            valueRange = 0f..maxOf(total, 1f),
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = trimDescription },
        )
        Row(Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.editor_anim_range, seconds(timing.trimStartMs), seconds(timing.trimEndMs)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.editor_anim_length, seconds(timing.trimEndMs - timing.trimStartMs)),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        SectionLabel(stringResource(R.string.editor_anim_fps))
        Segmented(
            options = StickerSource.Animated.FPS_CHOICES.map { it to stringResource(R.string.editor_anim_fps_value, it) },
            selected = timing.fps,
            onSelect = { actions.onAnimationEdit(AnimationEdit.Fps(it)) },
            enabled = enabled,
        )
        SizeEstimate(animation.estimateBytes)
        SecondaryButton(
            stringResource(if (animation.playing) R.string.editor_anim_stop else R.string.editor_anim_play),
            onClick = actions.onTogglePlayback,
            icon = if (animation.playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.editor_anim_background_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SizeEstimate(bytes: Int?) {
    Box(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (bytes == null) {
                    stringResource(R.string.editor_anim_estimating)
                } else {
                    stringResource(R.string.editor_anim_estimate, (bytes + 1023) / 1024, StickerSpec.ANIMATED_MAX_BYTES / 1024)
                },
                style = MaterialTheme.typography.labelLarge,
            )
            if (bytes != null && bytes > StickerSpec.ANIMATED_MAX_BYTES) {
                Text(
                    stringResource(R.string.editor_anim_over_limit),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Milliseconds as seconds with one decimal, e.g. 2.5. */
private fun seconds(ms: Long): Float = (ms / 100L) / 10f
