package com.ikanasinn.stikerin.feature.settings

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import com.ikanasinn.stikerin.core.data.repository.UserPreferencesRepository
import com.ikanasinn.stikerin.core.sync.BackupManager
import com.ikanasinn.stikerin.core.sync.BackupState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Messages about the backup, shown as a snackbar. */
enum class BackupMessage { SignInFailed, SignedOut, BackupDeleted, DeleteFailed }

sealed interface SettingsEvent {
    /** Opens the sign-in page; its result goes to [SettingsViewModel.onSignInResult]. */
    data class LaunchSignIn(val intent: Intent) : SettingsEvent

    data class Message(val message: BackupMessage) : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val crashLog: CrashLog,
    private val backup: BackupManager,
) : ViewModel() {
    private val _crashReport = MutableStateFlow(crashLog.read())

    /** The last crash's stack trace, kept on the phone so the user can copy and report it. */
    val crashReport: StateFlow<String?> = _crashReport.asStateFlow()

    fun clearCrashReport() {
        crashLog.clear()
        _crashReport.value = null
    }

    /** null while loading. */
    val authorName: StateFlow<String?> = preferences.authorName
        .map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun saveAuthor(name: String) {
        viewModelScope.launch { preferences.setAuthorName(name) }
    }

    /** null while loading. */
    val backupState: StateFlow<BackupState?> = backup.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _backupBusy = MutableStateFlow(false)

    /** True while signing in, signing out or deleting the backup. */
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val events = Channel<SettingsEvent>(Channel.BUFFERED)
    val eventFlow: Flow<SettingsEvent> = events.receiveAsFlow()

    fun signIn() = busy {
        val intent = attempt { backup.createSignInIntent() }
        events.send(if (intent != null) SettingsEvent.LaunchSignIn(intent) else SettingsEvent.Message(BackupMessage.SignInFailed))
    }

    /** [result] is null when the sign-in page was closed or could not be opened. */
    fun onSignInResult(result: Intent?) = busy {
        val ok = result != null && attempt { backup.completeSignIn(result) } == true
        if (!ok) events.send(SettingsEvent.Message(BackupMessage.SignInFailed))
    }

    fun syncNow() {
        backup.syncNow()
    }

    fun signOut() = busy {
        backup.signOut()
        events.send(SettingsEvent.Message(BackupMessage.SignedOut))
    }

    fun deleteBackup() = busy {
        val deleted = attempt { backup.deleteBackup() } != null
        events.send(SettingsEvent.Message(if (deleted) BackupMessage.BackupDeleted else BackupMessage.DeleteFailed))
    }

    private fun busy(action: suspend () -> Unit) {
        if (_backupBusy.value) return
        _backupBusy.value = true
        viewModelScope.launch {
            try {
                action()
            } finally {
                _backupBusy.value = false
            }
        }
    }

    /** null when [action] failed (no connection, the server refused, ...). */
    private suspend fun <T> attempt(action: suspend () -> T): T? = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
