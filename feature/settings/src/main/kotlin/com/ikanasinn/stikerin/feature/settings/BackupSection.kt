package com.ikanasinn.stikerin.feature.settings

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.component.ConfirmDialog
import com.ikanasinn.stikerin.core.designsystem.component.PrimaryButton
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.sync.BackupState
import com.ikanasinn.stikerin.core.sync.work.SyncError

/** The body of the backup section: sign-in, the sync status and the account actions. */
@Composable
internal fun BackupContent(
    state: BackupState,
    busy: Boolean,
    onSignIn: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteBackup: () -> Unit,
) {
    if (!state.configured) {
        Text(stringResource(R.string.backup_not_configured), style = MaterialTheme.typography.bodyMedium)
        return
    }
    if (!state.signedIn) {
        Text(stringResource(R.string.backup_intro), style = MaterialTheme.typography.bodyMedium)
        PrimaryButton(
            text = stringResource(R.string.backup_sign_in),
            onClick = onSignIn,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }

    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(statusText(state), style = MaterialTheme.typography.bodyMedium)
        state.record.lastError?.let { error ->
            Text(errorText(error), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        Text(
            lastSyncText(state.record.lastSuccessAt),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        usageText(state)?.let { usage ->
            Text(usage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    PrimaryButton(
        text = stringResource(R.string.backup_sync_now),
        onClick = onSyncNow,
        enabled = !state.running && !busy,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryButton(
            text = stringResource(R.string.backup_sign_out),
            onClick = onSignOut,
            enabled = !busy,
            modifier = Modifier.weight(1f),
        )
        SecondaryButton(
            text = stringResource(R.string.backup_delete),
            onClick = { confirmDelete = true },
            enabled = !busy,
            modifier = Modifier.weight(1f),
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.backup_delete_title),
            message = stringResource(R.string.backup_delete_message),
            confirmLabel = stringResource(R.string.backup_delete),
            onConfirm = {
                confirmDelete = false
                onDeleteBackup()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun statusText(state: BackupState): String = when {
    state.running -> stringResource(R.string.backup_running)
    state.pendingChanges > 0 ->
        pluralStringResource(R.plurals.backup_pending, state.pendingChanges, state.pendingChanges)
    else -> stringResource(R.string.backup_up_to_date)
}

@Composable
private fun errorText(error: SyncError): String = stringResource(
    when (error) {
        SyncError.Network -> R.string.backup_error_network
        SyncError.QuotaFull -> R.string.backup_error_quota
        SyncError.SignedOut -> R.string.backup_error_signed_out
        SyncError.SomePacksFailed -> R.string.backup_error_some_packs
        SyncError.Server -> R.string.backup_error_server
    },
)

@Composable
private fun lastSyncText(lastSuccessAt: Long?): String {
    if (lastSuccessAt == null) return stringResource(R.string.backup_never_synced)
    val context = LocalContext.current
    val formatted = DateUtils.formatDateTime(
        context,
        lastSuccessAt,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )
    return stringResource(R.string.backup_last_sync, formatted)
}

@Composable
private fun usageText(state: BackupState): String? {
    val used = state.record.usedBytes ?: return null
    val quota = state.record.quotaBytes ?: return null
    val context = LocalContext.current
    return stringResource(
        R.string.backup_usage,
        Formatter.formatShortFileSize(context, used),
        Formatter.formatShortFileSize(context, quota),
    )
}
