package com.ikanasinn.stikerin.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import com.ikanasinn.stikerin.core.data.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val crashLog: CrashLog,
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
}
