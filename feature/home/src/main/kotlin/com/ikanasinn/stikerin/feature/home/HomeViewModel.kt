package com.ikanasinn.stikerin.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.data.repository.UserPreferencesRepository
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class PackItem(
    val id: String,
    val name: String,
    val stickerCount: Int,
    val isAnimated: Boolean,
    /** Up to 4 rendered sticker files for the preview row. */
    val thumbnails: List<String>,
    val inWhatsApp: Boolean,
)

sealed interface HomeUiState {
    data object Loading : HomeUiState
    data class Success(val packs: List<PackItem>, val defaultAuthor: String) : HomeUiState
}

sealed interface HomeEvent {
    data class OpenPack(val packId: String) : HomeEvent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    private val whatsApp: WhatsAppGateway,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {

    private val addedPackIds = MutableStateFlow<Set<String>>(emptySet())
    private val events = Channel<HomeEvent>(Channel.BUFFERED)
    val eventFlow: Flow<HomeEvent> = events.receiveAsFlow()

    val uiState: StateFlow<HomeUiState> = combine(
        packRepository.observePacks(),
        addedPackIds,
        preferences.authorName,
    ) { packs, added, author ->
        HomeUiState.Success(
            packs = packs.map { (pack, stickers) ->
                PackItem(
                    id = pack.id,
                    name = pack.name,
                    stickerCount = stickers.size,
                    isAnimated = pack.isAnimated,
                    thumbnails = stickers.mapNotNull { it.renderedPath }.take(4),
                    inWhatsApp = pack.id in added,
                )
            },
            defaultAuthor = author.orEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState.Loading)

    /** Re-checks which packs are in WhatsApp (call when the screen resumes). */
    fun refreshWhatsAppStatus() {
        viewModelScope.launch {
            val packs = packRepository.observePacks().first()
            addedPackIds.value = withContext(io) {
                packs.filter { whatsApp.isPackAdded(it.pack.whatsAppId) }.map { it.pack.id }.toSet()
            }
        }
    }

    fun createPack(name: String, author: String, animated: Boolean = false) {
        viewModelScope.launch {
            val pack = packRepository.createPack(name, author, animated)
            if (preferences.authorName.first().isNullOrBlank()) preferences.setAuthorName(author)
            events.send(HomeEvent.OpenPack(pack.id))
        }
    }
}
