package com.ikanasinn.stikerin.feature.pack

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ikanasinn.stikerin.core.whatsapp.PackIssue

private fun kb(bytes: Long): Int = ((bytes + 1023) / 1024).toInt()

/** User-facing text for a validator issue. Sticker numbers are 1-based. */
@Composable
internal fun issueText(issue: PackIssue): String = when (issue) {
    PackIssue.InvalidIdentifier -> stringResource(R.string.issue_invalid_identifier)
    PackIssue.NameMissing -> stringResource(R.string.issue_name_missing)
    is PackIssue.NameTooLong -> stringResource(R.string.issue_name_too_long, issue.max)
    PackIssue.AuthorMissing -> stringResource(R.string.issue_author_missing)
    is PackIssue.AuthorTooLong -> stringResource(R.string.issue_author_too_long, issue.max)
    PackIssue.TrayMissing -> stringResource(R.string.issue_tray_missing)
    is PackIssue.TrayTooLarge -> stringResource(R.string.issue_tray_too_large, kb(issue.sizeBytes), kb(issue.limitBytes))
    is PackIssue.TrayWrongSize -> stringResource(R.string.issue_tray_wrong_size, issue.width, issue.height)
    is PackIssue.TooFewStickers -> stringResource(R.string.issue_too_few, issue.count, issue.min)
    is PackIssue.TooManyStickers -> stringResource(R.string.issue_too_many, issue.count, issue.max)
    is PackIssue.StickerFileMissing -> stringResource(R.string.issue_file_missing, issue.index + 1)
    is PackIssue.StickerTooLarge ->
        stringResource(R.string.issue_sticker_too_large, issue.index + 1, kb(issue.sizeBytes), kb(issue.limitBytes))
    is PackIssue.StickerWrongSize ->
        stringResource(R.string.issue_sticker_wrong_size, issue.index + 1, issue.width, issue.height)
    is PackIssue.EmojiCount -> stringResource(R.string.issue_emoji_count, issue.index + 1, issue.count)
    is PackIssue.MixedStickerTypes -> stringResource(R.string.issue_mixed_types, issue.index + 1)
    is PackIssue.FrameTooShort ->
        stringResource(R.string.issue_frame_too_short, issue.index + 1, issue.durationMs, issue.minMs)
    is PackIssue.AnimationTooLong ->
        stringResource(R.string.issue_animation_too_long, issue.index + 1, issue.durationMs, issue.maxMs)
}
