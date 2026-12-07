package com.ikanasinn.stikerin.feature.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ikanasinn.stikerin.core.designsystem.component.PrimaryButton
import com.ikanasinn.stikerin.core.designsystem.component.SecondaryButton
import com.ikanasinn.stikerin.core.designsystem.component.StikerinTextField
import com.ikanasinn.stikerin.core.designsystem.component.StikerinTopBar

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val stored by viewModel.authorName.collectAsStateWithLifecycle()
    val crashReport by viewModel.crashReport.collectAsStateWithLifecycle()
    val backupState by viewModel.backupState.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val signInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onSignInResult(it.data)
    }
    val messages = backupMessages()
    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is SettingsEvent.LaunchSignIn -> try {
                    signInLauncher.launch(event.intent)
                } catch (_: ActivityNotFoundException) {
                    viewModel.onSignInResult(null)
                }
                is SettingsEvent.Message -> snackbar.showSnackbar(messages.getValue(event.message))
            }
        }
    }
    @Suppress("DEPRECATION") // setText(AnnotatedString) is the simple synchronous API.
    val clipboard = LocalClipboardManager.current
    var author by rememberSaveable { mutableStateOf<String?>(null) }
    var saved by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(stored) { if (author == null && stored != null) author = stored }

    val context = LocalContext.current
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull().orEmpty()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { StikerinTopBar(title = stringResource(R.string.settings_title), onNavClick = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section(stringResource(R.string.settings_author_section)) {
                StikerinTextField(
                    value = author.orEmpty(),
                    onValueChange = { author = it; saved = false },
                    label = stringResource(R.string.settings_author_label),
                )
                Text(
                    stringResource(R.string.settings_author_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrimaryButton(
                    text = stringResource(if (saved) R.string.settings_saved else R.string.settings_save),
                    onClick = { author?.let(viewModel::saveAuthor); saved = true },
                    enabled = !author.isNullOrBlank() && !saved,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            backupState?.let { state ->
                Section(stringResource(R.string.backup_section)) {
                    BackupContent(
                        state = state,
                        busy = backupBusy,
                        onSignIn = viewModel::signIn,
                        onSyncNow = viewModel::syncNow,
                        onSignOut = viewModel::signOut,
                        onDeleteBackup = viewModel::deleteBackup,
                    )
                }
            }
            crashReport?.let { report ->
                Section(stringResource(R.string.settings_crash_section)) {
                    Text(stringResource(R.string.settings_crash_body), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        report.lineSequence().take(CRASH_PREVIEW_LINES).joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PrimaryButton(
                            text = stringResource(R.string.settings_crash_copy),
                            onClick = { clipboard.setText(AnnotatedString(report)) },
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryButton(
                            text = stringResource(R.string.settings_crash_clear),
                            onClick = viewModel::clearCrashReport,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Section(stringResource(R.string.settings_about_section)) {
                Text(stringResource(R.string.settings_version, version), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.settings_about_body), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.settings_license),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun backupMessages(): Map<BackupMessage, String> = mapOf(
    BackupMessage.SignInFailed to stringResource(R.string.backup_msg_sign_in_failed),
    BackupMessage.SignedOut to stringResource(R.string.backup_msg_signed_out),
    BackupMessage.BackupDeleted to stringResource(R.string.backup_msg_deleted),
    BackupMessage.DeleteFailed to stringResource(R.string.backup_msg_delete_failed),
)

private const val CRASH_PREVIEW_LINES = 6
