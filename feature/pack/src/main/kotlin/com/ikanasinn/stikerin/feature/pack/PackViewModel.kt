package com.ikanasinn.stikerin.feature.pack

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.data.repository.StickerRepository
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerPack
import com.ikanasinn.stikerin.core.whatsapp.AddToWhatsAppAction
import com.ikanasinn.stikerin.core.whatsapp.PackChecker
import com.ikanasinn.stikerin.core.whatsapp.PackIssue
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppContract
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppGateway
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface PackUiState {
    data object Loading : PackUiState
    data object NotFound : PackUiState
    data class Success(
        val pack: StickerPack,
        val stickers: List<Sticker>,
        val inWhatsApp: Boolean,
        val isBusy: Boolean,
    ) : PackUiState {
        val canAddMore: Boolean get() = stickers.size < MAX_STICKERS
    }

    companion object {
        const val MAX_STICKERS = 30
    }
}

enum class PackMessage { Added, NotAdded, NotInstalled, AlreadyInWhatsApp, TraySet, TrayFailed, LaunchFailed }

sealed interface PackEvent {
    data class LaunchWhatsApp(val intent: Intent) : PackEvent
    data class Message(val message: PackMessage) : PackEvent
    data class Rejected(val reason: String) : PackEvent
    data class Issues(val issues: List<PackIssue>) : PackEvent
    data object Deleted : PackEvent
}

@HiltViewModel
class PackViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val packRepository: PackRepository,
    private val stickerRepository: StickerRepository,
    private val whatsApp: WhatsAppGateway,
    private val checker: PackChecker,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {

    val packId: String = requireNotNull(savedStateHandle.get<String>(PACK_ID_ARG)) { "packId missing" }

    private val inWhatsApp = MutableStateFlow(false)
    private val busy = MutableStateFlow(false)
    private val events = Channel<PackEvent>(Channel.BUFFERED)
    val eventFlow: Flow<PackEvent> = events.receiveAsFlow()

    val uiState: StateFlow<PackUiState> = combine(
        packRepository.observePack(packId),
        inWhatsApp,
        busy,
    ) { pack, added, isBusy ->
        if (pack == null) {
            PackUiState.NotFound
        } else {
            PackUiState.Success(pack.pack, pack.stickers, added, isBusy)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PackUiState.Loading)

    fun refreshWhatsAppStatus() {
        viewModelScope.launch {
            val pack = packRepository.observePack(packId).first() ?: return@launch
            inWhatsApp.value = withContext(io) { whatsApp.isPackAdded(pack.pack.whatsAppId) }
        }
    }

    fun updateInfo(name: String, author: String) {
        viewModelScope.launch { packRepository.updatePackInfo(packId, name, author) }
    }

    fun deletePack() {
        viewModelScope.launch {
            packRepository.deletePack(packId)
            events.send(PackEvent.Deleted)
        }
    }

    fun deleteSticker(stickerId: String) {
        viewModelScope.launch { stickerRepository.deleteSticker(stickerId) }
    }

    fun updateEmojis(stickerId: String, emojis: List<String>) {
        if (emojis.isEmpty()) return
        viewModelScope.launch { stickerRepository.updateEmojis(stickerId, emojis) }
    }

    fun setTrayIcon(stickerId: String) {
        viewModelScope.launch {
            val ok = packRepository.setTrayIconFromSticker(packId, stickerId)
            events.send(PackEvent.Message(if (ok) PackMessage.TraySet else PackMessage.TrayFailed))
        }
    }

    /** Persists a new order (after a drag ends). */
    fun reorder(orderedIds: List<String>) {
        viewModelScope.launch { stickerRepository.reorder(packId, orderedIds) }
    }

    fun addToWhatsApp() {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                val pack = packRepository.observePack(packId).first() ?: return@launch
                val issues = withContext(io) { checker.check(pack) }
                if (issues.isNotEmpty()) {
                    events.send(PackEvent.Issues(issues))
                    return@launch
                }
                when (val action = withContext(io) { whatsApp.prepareAdd(pack.pack.whatsAppId, pack.pack.name) }) {
                    AddToWhatsAppAction.NotInstalled -> events.send(PackEvent.Message(PackMessage.NotInstalled))
                    AddToWhatsAppAction.AlreadyAdded -> {
                        // The version is bumped on every edit; notifying lets WhatsApp reload it.
                        withContext(io) { whatsApp.notifyPackChanged(pack.pack.whatsAppId) }
                        events.send(PackEvent.Message(PackMessage.AlreadyInWhatsApp))
                    }
                    is AddToWhatsAppAction.Launch -> events.send(PackEvent.LaunchWhatsApp(action.intent))
                }
            } finally {
                busy.update { false }
            }
        }
    }

    fun onLaunchFailed() {
        viewModelScope.launch { events.send(PackEvent.Message(PackMessage.LaunchFailed)) }
    }

    /** Handles WhatsApp's activity result, as in the sample's AddStickerPackActivity. */
    fun onWhatsAppResult(resultCode: Int, data: Intent?) {
        viewModelScope.launch {
            if (resultCode == Activity.RESULT_CANCELED) {
                val error = data?.getStringExtra(WhatsAppContract.EXTRA_VALIDATION_ERROR)
                events.send(
                    if (error != null) PackEvent.Rejected(error) else PackEvent.Message(PackMessage.NotAdded),
                )
            } else {
                events.send(PackEvent.Message(PackMessage.Added))
            }
            refreshWhatsAppStatus()
        }
    }

    companion object {
        const val PACK_ID_ARG = "packId"
    }
}
