package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ikanasinn.stikerin.core.data.repository.StickerEdit
import com.ikanasinn.stikerin.core.data.repository.StickerRepository
import com.ikanasinn.stikerin.core.data.repository.UpdateStickerResult
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.SegmentationAvailability
import com.ikanasinn.stikerin.core.segmentation.SubjectSegmenterGateway
import com.ikanasinn.stikerin.feature.editor.mask.BrushMode
import com.ikanasinn.stikerin.feature.editor.mask.BrushSettings
import com.ikanasinn.stikerin.feature.editor.mask.BrushTool
import com.ikanasinn.stikerin.feature.editor.mask.MaskHistory
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class PreviewBackground { Checker, White, Black }

/** State of the "Hapus otomatis" feature. */
sealed interface AutoRemoveStatus {
    data object Idle : AutoRemoveStatus
    data object Checking : AutoRemoveStatus

    /** Model download in progress; [progress] 0..1 or null when unknown. */
    data class Downloading(val progress: Float?) : AutoRemoveStatus
    data object Running : AutoRemoveStatus

    /** No Google Play services: the toggle is disabled, the manual brush still works. */
    data object Unsupported : AutoRemoveStatus
    data object Failed : AutoRemoveStatus
}

sealed interface EditorError {
    data class TooLarge(val sizeBytes: Int, val limitBytes: Int) : EditorError
    data object SaveFailed : EditorError
    data object NotFound : EditorError
}

data class EditorUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val source: Bitmap? = null,
    /** The working mask. Edited in place; [maskRevision] changes on every edit. */
    val mask: AlphaMask? = null,
    val maskRevision: Long = 0,
    /** The "Hapus otomatis" toggle. */
    val autoRemove: Boolean = false,
    val autoStatus: AutoRemoveStatus = AutoRemoveStatus.Idle,
    val brush: BrushSettings = BrushSettings(),
    val preview: PreviewBackground = PreviewBackground.Checker,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val hasChanges: Boolean = false,
    val saving: Boolean = false,
    val confirmDiscard: Boolean = false,
    val error: EditorError? = null,
) {
    val autoBusy: Boolean
        get() = autoStatus is AutoRemoveStatus.Checking ||
            autoStatus is AutoRemoveStatus.Downloading ||
            autoStatus is AutoRemoveStatus.Running

    /** Brush, undo and the toggle are locked while saving or while auto removal runs. */
    val canEdit: Boolean get() = mask != null && !saving && !autoBusy
    val canToggleAuto: Boolean get() = canEdit && autoStatus != AutoRemoveStatus.Unsupported
    val canSave: Boolean get() = canEdit && hasChanges
}

sealed interface EditorEvent {
    data object Saved : EditorEvent
    data object Close : EditorEvent
}

/** One undoable editor state. */
private data class Snapshot(val mask: AlphaMask, val autoRemove: Boolean)

@HiltViewModel
class EditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val stickerRepository: StickerRepository,
    private val segmenter: SubjectSegmenterGateway,
) : ViewModel() {

    val stickerId: String = checkNotNull(savedStateHandle[STICKER_ID_ARG]) { "Missing $STICKER_ID_ARG" }
    private val autoRemoveOnOpen: Boolean = savedStateHandle[AUTO_REMOVE_ARG] ?: false

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState

    private val events = Channel<EditorEvent>(Channel.BUFFERED)
    val eventFlow: Flow<EditorEvent> = events.receiveAsFlow()

    private val history = MaskHistory<Snapshot>()

    /** What is saved on disk, to tell whether there are unsaved changes. */
    private var saved: Snapshot? = null
    private var lastPoint: MaskPoint? = null

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val editable = stickerRepository.getEditable(stickerId)
        if (editable == null) {
            _uiState.update { it.copy(loading = false, notFound = true) }
            return
        }
        val source = editable.source
        val mask = editable.mask?.takeIf { it.width == source.width && it.height == source.height }
            ?: AlphaMask.opaque(source.width, source.height)
        val autoRemove = !editable.sticker.keepBackground
        saved = Snapshot(mask.copy(), autoRemove)
        val unsupported = segmenter.availability() == SegmentationAvailability.Unsupported
        _uiState.update {
            it.copy(
                loading = false,
                source = source,
                mask = mask,
                autoRemove = autoRemove,
                autoStatus = if (unsupported) AutoRemoveStatus.Unsupported else AutoRemoveStatus.Idle,
            )
        }
        // A sticker fresh from the picker gets its background removed right away.
        if (autoRemoveOnOpen && editable.mask == null && !unsupported) runAutoRemove()
    }

    fun setAutoRemove(enabled: Boolean) {
        val state = _uiState.value
        if (!state.canToggleAuto || enabled == state.autoRemove) return
        if (enabled) {
            runAutoRemove()
        } else {
            val mask = state.mask ?: return
            applyChange(Snapshot(AlphaMask.opaque(mask.width, mask.height), autoRemove = false))
        }
    }

    /** Retries after a failed download or segmentation. */
    fun retryAutoRemove() {
        if (_uiState.value.autoStatus == AutoRemoveStatus.Failed) runAutoRemove()
    }

    private fun runAutoRemove() {
        val source = _uiState.value.source ?: return
        _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Checking) }
        viewModelScope.launch {
            val ready = segmenter.ensureModel { progress ->
                _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Downloading(progress)) }
            }
            if (!ready) {
                val unsupported = segmenter.availability() == SegmentationAvailability.Unsupported
                _uiState.update {
                    it.copy(autoStatus = if (unsupported) AutoRemoveStatus.Unsupported else AutoRemoveStatus.Failed)
                }
                return@launch
            }
            _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Running) }
            val mask = try {
                segmenter.segment(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (mask == null || mask.width != source.width || mask.height != source.height) {
                _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Failed) }
                return@launch
            }
            _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Idle) }
            applyChange(Snapshot(mask, autoRemove = true))
        }
    }

    /** Replaces the whole editor state, recording the old one for undo. */
    private fun applyChange(next: Snapshot) {
        val state = _uiState.value
        val current = state.mask ?: return
        history.push(Snapshot(current, state.autoRemove))
        show(next)
    }

    private fun show(snapshot: Snapshot) {
        _uiState.update {
            it.copy(
                mask = snapshot.mask,
                autoRemove = snapshot.autoRemove,
                maskRevision = it.maskRevision + 1,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                hasChanges = snapshot != saved,
            )
        }
    }

    // region Brush

    fun setBrushMode(mode: BrushMode) = _uiState.update { it.copy(brush = it.brush.copy(mode = mode)) }

    fun setBrushRadius(radius: Float) = _uiState.update {
        it.copy(brush = it.brush.copy(radius = radius.coerceIn(BrushSettings.MIN_RADIUS, BrushSettings.MAX_RADIUS)))
    }

    fun setBrushFeather(feather: Float) = _uiState.update {
        it.copy(brush = it.brush.copy(feather = feather.coerceIn(0f, 1f)))
    }

    fun strokeStart(point: MaskPoint) {
        val state = _uiState.value
        val mask = state.mask ?: return
        if (!state.canEdit) return
        history.push(Snapshot(mask.copy(), state.autoRemove))
        lastPoint = point
        BrushTool.dab(mask, point, state.brush)
        touched(mask)
    }

    fun strokeMove(point: MaskPoint) {
        val from = lastPoint ?: return
        val state = _uiState.value
        val mask = state.mask ?: return
        BrushTool.line(mask, from, point, state.brush)
        lastPoint = point
        touched(mask)
    }

    fun strokeEnd() {
        lastPoint = null
    }

    /** A second finger turned the stroke into a zoom/pan: put the mask back as it was. */
    fun strokeCancel() {
        if (lastPoint == null) return
        lastPoint = null
        val before = history.discardLast() ?: return
        show(before)
    }

    private fun touched(mask: AlphaMask) {
        _uiState.update {
            it.copy(
                maskRevision = it.maskRevision + 1,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                hasChanges = Snapshot(mask, it.autoRemove) != saved,
            )
        }
    }

    // endregion

    fun undo() {
        val state = _uiState.value
        val mask = state.mask ?: return
        if (!state.canEdit) return
        history.undo(Snapshot(mask, state.autoRemove))?.let(::show)
    }

    fun redo() {
        val state = _uiState.value
        val mask = state.mask ?: return
        if (!state.canEdit) return
        history.redo(Snapshot(mask, state.autoRemove))?.let(::show)
    }

    fun setPreview(preview: PreviewBackground) = _uiState.update { it.copy(preview = preview) }

    fun save() {
        val state = _uiState.value
        val mask = state.mask ?: return
        if (!state.canSave) return
        _uiState.update { it.copy(saving = true, error = null) }
        val snapshot = Snapshot(mask.copy(), state.autoRemove)
        viewModelScope.launch {
            val error = try {
                // A mask that keeps everything is the same as no mask.
                val toSave = snapshot.mask.takeUnless { it.isFullyOpaque }
                when (val result = stickerRepository.updateSticker(stickerId, StickerEdit(toSave, keepBackground = !snapshot.autoRemove))) {
                    is UpdateStickerResult.Success -> null
                    UpdateStickerResult.NotFound -> EditorError.NotFound
                    is UpdateStickerResult.TooLarge -> EditorError.TooLarge(result.smallestSize, result.limitBytes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EditorError.SaveFailed
            } catch (e: OutOfMemoryError) {
                EditorError.SaveFailed
            }
            if (error == null) saved = snapshot
            _uiState.update {
                it.copy(
                    saving = false,
                    error = error,
                    hasChanges = it.mask?.let { m -> Snapshot(m, it.autoRemove) != saved } ?: false,
                )
            }
            if (error == null) events.send(EditorEvent.Saved)
        }
    }

    /** Close button / system back: asks before throwing away unsaved changes. */
    fun requestClose() {
        // A save in progress cannot be discarded (it commits regardless); it closes when done.
        if (_uiState.value.saving) return
        if (_uiState.value.hasChanges && !_uiState.value.notFound) {
            _uiState.update { it.copy(confirmDiscard = true) }
        } else {
            viewModelScope.launch { events.send(EditorEvent.Close) }
        }
    }

    fun dismissDiscard() = _uiState.update { it.copy(confirmDiscard = false) }

    fun discardAndClose() {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(confirmDiscard = false) }
        viewModelScope.launch { events.send(EditorEvent.Close) }
    }

    fun dismissError() = _uiState.update { it.copy(error = null) }

    companion object {
        const val STICKER_ID_ARG = "stickerId"
        const val AUTO_REMOVE_ARG = "autoRemove"
    }
}
