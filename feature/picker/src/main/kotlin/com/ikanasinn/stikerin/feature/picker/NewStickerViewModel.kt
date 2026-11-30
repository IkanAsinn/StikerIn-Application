package com.ikanasinn.stikerin.feature.picker

import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.CropMath
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.data.repository.StickerRepository
import com.ikanasinn.stikerin.core.data.repository.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class PackChoice(val id: String, val name: String, val stickerCount: Int)

sealed interface NewStickerError {
    data object Decode : NewStickerError
    data class TooLarge(val sizeBytes: Int, val limitBytes: Int) : NewStickerError
    data object PackFull : NewStickerError
    data object PackMissing : NewStickerError
    data object WrongPackType : NewStickerError
    data object SaveFailed : NewStickerError
}

/** A picked GIF or video, already copied into the app's cache. */
data class AnimatedPick(val file: File, val isGif: Boolean, val durationMs: Long)

data class NewStickerUiState(
    /** The photo, or the first frame of [animated]. */
    val image: Bitmap? = null,
    val animated: AnimatedPick? = null,
    val loading: Boolean = false,
    val crop: CropState = CropState(),
    val emojis: List<String> = emptyList(),
    val saving: Boolean = false,
    val error: NewStickerError? = null,
    /** null = the user picks a pack when saving. */
    val targetPackId: String? = null,
) {
    val canSave: Boolean get() = image != null && !saving && !loading
    val isAnimated: Boolean get() = animated != null
}

sealed interface NewStickerEvent {
    data class Saved(val packId: String, val stickerId: String) : NewStickerEvent
    data object ChoosePack : NewStickerEvent
}

@HiltViewModel
class NewStickerViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val packRepository: PackRepository,
    private val stickerRepository: StickerRepository,
    private val preferences: UserPreferencesRepository,
    private val imageSource: StickerImageSource,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        NewStickerUiState(targetPackId = savedStateHandle.get<String>(PACK_ID_ARG)),
    )
    val uiState: StateFlow<NewStickerUiState> = _uiState

    private var loadJob: Job? = null

    private val events = Channel<NewStickerEvent>(Channel.BUFFERED)
    val eventFlow: Flow<NewStickerEvent> = events.receiveAsFlow()

    /** Packs of the picked kind (static or animated) that still have room, for the chooser. */
    val packChoices: StateFlow<List<PackChoice>> = combine(
        packRepository.observePacks(),
        _uiState.map { it.isAnimated }.distinctUntilChanged(),
    ) { packs, animated ->
        packs.filter { it.pack.isAnimated == animated && it.stickers.size < MAX_STICKERS }
            .map { PackChoice(it.pack.id, it.pack.name, it.stickers.size) }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val defaultAuthor: StateFlow<String> = preferences.authorName
        .map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** True once a photo was picked (survives process death via the saved URI). */
    val hasSource: Boolean get() = savedStateHandle.get<String>(SOURCE_URI_KEY) != null

    init {
        savedStateHandle.get<String>(SOURCE_URI_KEY)?.let { load(Uri.parse(it)) }
    }

    fun onImagePicked(uri: Uri) {
        // The current pick's file may be in use by a save; the button is disabled meanwhile.
        if (_uiState.value.saving) return
        savedStateHandle[SOURCE_URI_KEY] = uri.toString()
        load(uri)
    }

    private fun load(uri: Uri) {
        // Only the latest pick counts; an older one still copying is dropped.
        loadJob?.cancel()
        _uiState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            var opened: PickedMedia? = null
            val media = try {
                withContext(io) { imageSource.open(uri).also { opened = it } }
            } catch (e: CancellationException) {
                // Superseded or closed: the copy it made is not needed.
                opened?.let { imageSource.release(it) }
                throw e
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            val previous = _uiState.value.animated
            _uiState.update {
                when (media) {
                    // Nothing of the previous pick stays: Save must not use it by mistake.
                    null -> it.copy(loading = false, image = null, animated = null, error = NewStickerError.Decode)
                    is PickedMedia.Still -> it.copy(loading = false, image = media.bitmap, animated = null, crop = CropMath.fill())
                    is PickedMedia.Animated -> it.copy(
                        loading = false,
                        image = media.firstFrame,
                        animated = AnimatedPick(media.file, media.isGif, media.durationMs),
                        crop = CropMath.fill(),
                    )
                }
            }
            previous?.let { imageSource.release(it.file) }
        }
    }

    override fun onCleared() {
        // The copy is only needed until it is saved into a pack.
        loadJob?.cancel()
        _uiState.value.animated?.let { imageSource.release(it.file) }
    }

    fun onGesture(centroidX: Float, centroidY: Float, panX: Float, panY: Float, zoomChange: Float) {
        _uiState.update { state ->
            val image = state.image ?: return@update state
            state.copy(
                crop = CropMath.applyGesture(
                    state.crop, image.width, image.height, centroidX, centroidY, panX, panY, zoomChange,
                ),
            )
        }
    }

    fun fit() = _uiState.update { s -> s.image?.let { s.copy(crop = CropMath.fit(it.width, it.height)) } ?: s }

    fun fill() = _uiState.update { it.copy(crop = CropMath.fill()) }

    fun setEmojis(emojis: List<String>) = _uiState.update { it.copy(emojis = emojis.take(MAX_EMOJIS)) }

    fun dismissError() = _uiState.update { it.copy(error = null) }

    /** Saves to the target pack, or asks the UI to show the pack chooser. */
    fun save() {
        val target = _uiState.value.targetPackId
        if (target == null) {
            viewModelScope.launch { events.send(NewStickerEvent.ChoosePack) }
        } else {
            saveTo(target)
        }
    }

    fun saveTo(packId: String) = startSave { packId }

    /** Creates a pack and saves into it. If saving then fails, a retry reuses the new pack. */
    fun createPackAndSave(name: String, author: String) = startSave {
        val pack = packRepository.createPack(name, author, isAnimated = _uiState.value.isAnimated)
        _uiState.update { it.copy(targetPackId = pack.id) }
        if (preferences.authorName.first().isNullOrBlank()) preferences.setAuthorName(author)
        pack.id
    }

    private fun startSave(resolvePackId: suspend () -> String) {
        val state = _uiState.value
        val image = state.image ?: return
        if (!state.canSave) return
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            var packId: String? = null
            var stickerId: String? = null
            // WhatsApp needs at least one emoji per sticker; it can be changed later in the pack.
            val emojis = state.emojis.ifEmpty { listOf(DEFAULT_EMOJI) }
            val error = try {
                packId = resolvePackId()
                val animated = state.animated
                val result = if (animated != null) {
                    stickerRepository.addAnimatedSticker(packId, animated.file, animated.isGif, state.crop, emojis)
                } else {
                    val rendered = withContext(io) { imageSource.render(image, state.crop) }
                    stickerRepository.addStaticSticker(packId, rendered, emojis)
                }
                when (result) {
                    is AddStickerResult.Success -> {
                        stickerId = result.sticker.id
                        null
                    }
                    AddStickerResult.PackFull -> NewStickerError.PackFull
                    AddStickerResult.PackNotFound -> NewStickerError.PackMissing
                    AddStickerResult.WrongPackType -> NewStickerError.WrongPackType
                    is AddStickerResult.TooLarge -> NewStickerError.TooLarge(result.smallestSize, result.limitBytes)
                    AddStickerResult.UnreadableSource -> NewStickerError.Decode
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // IO failure (e.g. disk full) or a failed invariant: report instead of crashing.
                NewStickerError.SaveFailed
            } catch (e: OutOfMemoryError) {
                NewStickerError.SaveFailed
            }
            _uiState.update { it.copy(saving = false, error = error) }
            if (error == null && packId != null && stickerId != null) {
                events.send(NewStickerEvent.Saved(packId, stickerId))
            }
        }
    }

    companion object {
        const val PACK_ID_ARG = "packId"

        /** Given to a sticker saved without an emoji. */
        const val DEFAULT_EMOJI = "\uD83D\uDE42"
        private const val SOURCE_URI_KEY = "sourceUri"
        private const val MAX_STICKERS = 30
        private const val MAX_EMOJIS = 3
    }
}
