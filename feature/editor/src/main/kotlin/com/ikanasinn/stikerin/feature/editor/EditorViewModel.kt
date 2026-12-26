package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ikanasinn.stikerin.core.data.di.DefaultDispatcher
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.data.render.LayerPainter
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.data.repository.AnimatedTiming
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.data.repository.StickerEdit
import com.ikanasinn.stikerin.core.data.repository.StickerRepository
import com.ikanasinn.stikerin.core.data.repository.UpdateStickerResult
import com.ikanasinn.stikerin.core.effects.EffectPreset
import com.ikanasinn.stikerin.core.effects.QualityEffects
import com.ikanasinn.stikerin.core.fonts.FontCategory
import com.ikanasinn.stikerin.core.fonts.FontOrigin
import com.ikanasinn.stikerin.core.fonts.FontRepository
import com.ikanasinn.stikerin.core.fonts.ImportFontResult
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.Shadow
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.model.Stroke
import com.ikanasinn.stikerin.core.model.TextAlign
import com.ikanasinn.stikerin.core.model.TextBackground
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.SegmentationAvailability
import com.ikanasinn.stikerin.core.segmentation.SubjectSegmenterGateway
import com.ikanasinn.stikerin.feature.editor.animation.AnimationPreviewer
import com.ikanasinn.stikerin.feature.editor.animation.TrimMath
import com.ikanasinn.stikerin.feature.editor.canvas.LayerGeometry
import com.ikanasinn.stikerin.feature.editor.canvas.LocalRect
import com.ikanasinn.stikerin.feature.editor.image.LayerImageLoader
import com.ikanasinn.stikerin.feature.editor.mask.BrushMode
import com.ikanasinn.stikerin.feature.editor.mask.BrushSettings
import com.ikanasinn.stikerin.feature.editor.mask.BrushTool
import com.ikanasinn.stikerin.feature.editor.mask.MaskHistory
import com.ikanasinn.stikerin.feature.editor.mask.MaskPoint
import com.ikanasinn.stikerin.feature.editor.mask.SmartEdgeGuide
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.max

/** One undoable editor state. Masks inside are never edited in place once recorded. */
private data class Snapshot(
    val mask: AlphaMask,
    val autoRemove: Boolean,
    val layers: List<Layer>,
    val images: Map<String, EditorImage>,
    val effect: QualityEffect?,
    /** Trim and fps of an animated sticker; null for a static one. */
    val timing: AnimatedTiming? = null,
    /** The "Rapatkan otomatis" toggle: zoom the saved sticker to its content. */
    val autoFit: Boolean = true,
)

/** What a stroke paints on. */
private sealed interface StrokeTarget {
    data object Base : StrokeTarget
    data class Image(val layerId: String) : StrokeTarget
}

@HiltViewModel
class EditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val stickerRepository: StickerRepository,
    private val packRepository: PackRepository,
    private val segmenter: SubjectSegmenterGateway,
    private val fontRepository: FontRepository,
    private val renderer: StickerRenderer,
    private val imageLoader: LayerImageLoader,
    private val animationPreviewer: AnimationPreviewer,
    @DefaultDispatcher private val renderDispatcher: CoroutineDispatcher,
) : ViewModel() {

    val stickerId: String = checkNotNull(savedStateHandle[STICKER_ID_ARG]) { "Missing $STICKER_ID_ARG" }
    /** True for a sticker fresh from the picker. The background is not removed until the user turns it on. */
    private val openedFromPicker: Boolean = savedStateHandle[AUTO_REMOVE_ARG] ?: false

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState

    private val events = Channel<EditorEvent>(Channel.BUFFERED)
    val eventFlow: Flow<EditorEvent> = events.receiveAsFlow()

    /** Draws layers on the canvas exactly like the final render does. */
    val painter: LayerPainter get() = renderer.painter

    private val history = MaskHistory<Snapshot>()

    /** What is saved on disk, to tell whether there are unsaved changes. */
    private var saved: Snapshot? = null

    /** Consecutive edits with the same key (slider drags, typing) form one undo step. */
    private var coalesceKey: Any? = null

    /**
     * The last "keep text sharp" choice. It outlives the effect itself: dragging every slider back
     * to neutral stores no effect, and the next change should bring the choice back.
     */
    private var keepTextSharp = false

    private var lastPoint: MaskPoint? = null
    private var strokeTarget: StrokeTarget? = null
    private var strokeGuide: SmartEdgeGuide? = null

    /** ARGB pixels for smart edge, by image (base source or image layer); images never change in place. */
    private val guidePixels = mutableMapOf<Bitmap, IntArray>()

    /** The state before the layer gesture in progress. */
    private var gestureBefore: Snapshot? = null
    private var gestureLayerId: String? = null

    private val previewRequests = MutableStateFlow(0L)
    private val estimateRequests = MutableStateFlow(0L)

    /** The animated source as saved (path and crop never change in the editor). */
    private var animatedSource: StickerSource.Animated? = null
    private var playback: Job? = null

    /** The timing whose frames are playing. */
    private var playingTiming: AnimatedTiming? = null

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            fontRepository.fonts.collect { fonts ->
                _uiState.update { it.copy(fonts = fonts, fontDownloadsSupported = fontRepository.downloadsSupported) }
            }
        }
        viewModelScope.launch {
            packRepository.observePacks().collect { packs ->
                val choices = packs.flatMap { pack ->
                    pack.stickers.mapNotNull { sticker ->
                        val path = sticker.renderedPath ?: return@mapNotNull null
                        if (sticker.id == stickerId) null else StickerChoice(sticker.id, pack.pack.name, path)
                    }
                }
                _uiState.update { it.copy(stickerChoices = choices) }
            }
        }
        viewModelScope.launch {
            previewRequests.collectLatest { request ->
                if (request == 0L) return@collectLatest
                // Debounce: a slider drag or a stroke asks many times per second.
                delay(PREVIEW_DEBOUNCE_MS)
                renderPreview()
            }
        }
        viewModelScope.launch {
            estimateRequests.collectLatest { request ->
                if (request == 0L) return@collectLatest
                delay(ESTIMATE_DEBOUNCE_MS)
                estimateSize()
            }
        }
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
        val sticker = editable.sticker
        val images = editable.images.mapValues { EditorImage(it.value.bitmap, it.value.mask) }
        val animated = sticker.source as? StickerSource.Animated
        animatedSource = animated
        val timing = animated?.let { AnimatedTiming(it.trimStartMs, it.trimEndMs, it.fps) }
        val snapshot = Snapshot(mask, !sticker.keepBackground && animated == null, sticker.layers, images, sticker.effect, timing, sticker.autoFit)
        saved = snapshot
        snapshot.effect?.let { keepTextSharp = it.keepTextSharp }
        val unsupported = try {
            segmenter.availability() == SegmentationAvailability.Unsupported
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        _uiState.update {
            it.copy(
                loading = false,
                autoErrorDetail = if (unsupported) segmenter.lastError else null,
                source = source,
                mask = mask,
                autoRemove = snapshot.autoRemove,
                autoFit = snapshot.autoFit,
                layers = snapshot.layers,
                images = snapshot.images,
                effect = snapshot.effect,
                autoStatus = if (unsupported) AutoRemoveStatus.Unsupported else AutoRemoveStatus.Idle,
                isNew = openedFromPicker,
                timing = timing,
                tab = if (animated != null) EditorTab.Animation else it.tab,
                animation = animated?.let { _ -> AnimationUi(durationMs = maxOf(timing!!.trimEndMs, 1)) },
            )
        }
        requestPreview()
        if (animated != null) {
            loadAnimation(animated)
            return
        }
    }

    private fun EditorUiState.snapshot(): Snapshot? =
        mask?.let { Snapshot(it, autoRemove, layers, images, effect, timing, autoFit) }

    /** Replaces the editor state, recording the old one for undo (once per [coalesce] key). */
    private fun applyChange(next: Snapshot, coalesce: Any? = null) {
        val current = _uiState.value.snapshot() ?: return
        if (coalesce == null || coalesce != coalesceKey) history.push(current)
        coalesceKey = coalesce
        show(next)
    }

    /** Ends the current slider drag or typing session, so the next change gets its own undo step. */
    fun endEdit() {
        coalesceKey = null
    }

    private fun show(snapshot: Snapshot) {
        // Any shown effect (a preset, undo, redo) updates the remembered choice.
        snapshot.effect?.let { keepTextSharp = it.keepTextSharp }
        _uiState.update { state ->
            state.copy(
                mask = snapshot.mask,
                autoRemove = snapshot.autoRemove,
                autoFit = snapshot.autoFit,
                layers = snapshot.layers,
                images = snapshot.images,
                effect = snapshot.effect,
                timing = snapshot.timing,
                selectedLayerId = state.selectedLayerId?.takeIf { id -> snapshot.layers.any { it.id == id } },
                maskRevision = state.maskRevision + 1,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                hasChanges = snapshot != saved,
            )
        }
        requestPreview()
        if (snapshot.timing != null) {
            // Frames of another trim or fps would play the wrong clip.
            if (snapshot.timing != playingTiming) stopPlayback()
            requestEstimate()
        }
    }

    private fun editLayers(coalesce: Any? = null, transform: (Snapshot) -> Snapshot) {
        val state = _uiState.value
        if (!state.canEdit) return
        val current = state.snapshot() ?: return
        applyChange(transform(current), coalesce)
    }

    // region Tabs and selection

    fun selectTab(tab: EditorTab) {
        if (!_uiState.value.isTabEnabled(tab)) return
        val previous = _uiState.value
        _uiState.update { state ->
            val keep = when (tab) {
                EditorTab.Text -> state.selectedLayer is Layer.Text
                EditorTab.Image -> state.selectedLayer is Layer.Image
                else -> true
            }
            val selected = when {
                keep -> state.selectedLayerId
                tab == EditorTab.Text -> state.layers.lastOrNull { it is Layer.Text && !it.hidden }?.id
                tab == EditorTab.Image -> state.layers.lastOrNull { it is Layer.Image && !it.hidden }?.id
                else -> null
            }
            state.copy(tab = tab, selectedLayerId = selected, imageMaskEditing = false)
        }
        coalesceKey = null
        onPreviewFitChanged(previous)
    }

    fun selectTextSubTab(subTab: TextSubTab) = _uiState.update { it.copy(textSubTab = subTab) }

    /** From the layer list: selects the layer and opens its tab. */
    fun selectLayer(id: String) {
        val layer = _uiState.value.layers.firstOrNull { it.id == id } ?: return
        val tab = if (layer is Layer.Text) EditorTab.Text else EditorTab.Image
        val previous = _uiState.value
        _uiState.update { it.copy(selectedLayerId = id, tab = tab, imageMaskEditing = false) }
        coalesceKey = null
        onPreviewFitChanged(previous)
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedLayerId = null, imageMaskEditing = false) }
        coalesceKey = null
    }

    /** The layer's untransformed area, for hit tests and the selection frame. */
    fun layerBounds(layer: Layer): LocalRect {
        val image = (layer as? Layer.Image)?.let { _uiState.value.images[it.id] }
        val r = painter.localBounds(layer, image?.bitmap?.width ?: 0, image?.bitmap?.height ?: 0)
        return LocalRect(r.left, r.top, r.right, r.bottom)
    }

    fun typeface(fontId: String): Typeface = fontRepository.resolve(fontId)

    // endregion

    // region Layer list

    fun toggleLayerHidden(id: String) = editLayers { s ->
        s.copy(
            layers = s.layers.map { layer ->
                if (layer.id != id) return@map layer
                when (layer) {
                    is Layer.Text -> layer.copy(hidden = !layer.hidden)
                    is Layer.Image -> layer.copy(hidden = !layer.hidden)
                }
            },
        )
    }

    fun deleteLayer(id: String) = editLayers { s ->
        s.copy(layers = s.layers.filterNot { it.id == id }, images = s.images - id)
    }

    /** [orderedIds] bottom to top; must contain exactly the current layers. */
    fun reorderLayers(orderedIds: List<String>) {
        val byId = _uiState.value.layers.associateBy { it.id }
        if (orderedIds.toSet() != byId.keys || orderedIds.size != byId.size) return
        if (orderedIds == _uiState.value.layers.map { it.id }) return
        editLayers { s -> s.copy(layers = orderedIds.map(byId::getValue)) }
    }

    // endregion

    // region Layer gestures (Teks and Gambar tabs)

    /**
     * A finger went down on the canvas at [point] (sticker px). Grabs the topmost visible layer of
     * the current tab's kind under it; returns false (and clears the selection) if there is none.
     */
    fun layerGestureStart(point: MaskPoint): Boolean {
        val state = _uiState.value
        if (!state.canEdit) return false
        val wanted: (Layer) -> Boolean = when (state.tab) {
            EditorTab.Text -> { l -> l is Layer.Text }
            EditorTab.Image -> { l -> l is Layer.Image }
            else -> return false
        }
        val selected = state.selectedLayer?.takeIf { wanted(it) && !it.hidden }
        // The selected layer wins when touched, so a small layer under a big one stays reachable.
        val hit = selected?.takeIf { LayerGeometry.hit(it, layerBounds(it), point, HIT_SLOP) }
            ?: state.layers.lastOrNull { !it.hidden && wanted(it) && LayerGeometry.hit(it, layerBounds(it), point, HIT_SLOP) }
        if (hit == null) {
            clearSelection()
            return false
        }
        _uiState.update { it.copy(selectedLayerId = hit.id) }
        gestureBefore = state.snapshot()
        gestureLayerId = hit.id
        coalesceKey = null
        return true
    }

    /** Moves by ([dx], [dy]) sticker px, scales by [zoom] and rotates by [rotationDeg] the grabbed layer. */
    fun layerGestureTransform(dx: Float, dy: Float, zoom: Float, rotationDeg: Float) {
        val id = gestureLayerId ?: return
        _uiState.update { state ->
            val layers = state.layers.map { if (it.id == id) LayerGeometry.transform(it, dx, dy, zoom, rotationDeg) else it }
            val next = state.copy(layers = layers)
            next.copy(hasChanges = next.snapshot() != saved)
        }
        requestPreview()
    }

    fun layerGestureEnd() {
        val before = gestureBefore ?: return
        gestureBefore = null
        gestureLayerId = null
        if (_uiState.value.layers != before.layers) {
            history.push(before)
            _uiState.update { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) }
        }
    }

    // endregion

    // region Text

    /** Adds a text layer with [defaultText] (from strings.xml) and selects it. */
    fun addTextLayer(defaultText: String) {
        val layer = Layer.Text(
            id = newId(),
            text = defaultText,
            fontId = DEFAULT_TEXT_FONT,
            sizeSp = DEFAULT_TEXT_SIZE,
            colorArgb = Color.WHITE,
            bold = false,
            allCaps = true,
            align = TextAlign.CENTER,
            letterSpacingEm = 0f,
            lineHeight = DEFAULT_LINE_HEIGHT,
            curveDeg = 0f,
            outline = Stroke(Color.BLACK, DEFAULT_OUTLINE),
            shadow = null,
            background = null,
            x = STICKER_CENTER,
            y = DEFAULT_TEXT_Y,
            scale = 1f,
            rotationDeg = 0f,
        )
        addLayer(layer, image = null)
    }

    fun editText(edit: TextEdit) {
        val layer = _uiState.value.selectedText ?: return
        val next = applyTextEdit(layer, edit)
        if (next == layer) return
        // Typing and slider drags become one undo step per field.
        val key = when (edit) {
            is TextEdit.Content, is TextEdit.Size, is TextEdit.LetterSpacing, is TextEdit.LineHeight,
            is TextEdit.Curve, is TextEdit.OutlineWidth,
            -> layer.id to edit::class
            else -> null
        }
        editLayers(key) { s -> s.copy(layers = s.layers.map { if (it.id == layer.id) next else it }) }
    }

    private fun applyTextEdit(layer: Layer.Text, edit: TextEdit): Layer.Text = when (edit) {
        is TextEdit.Content -> layer.copy(text = edit.text.take(MAX_TEXT_LENGTH))
        is TextEdit.Font -> layer.copy(fontId = edit.fontId)
        is TextEdit.Size -> layer.copy(sizeSp = edit.size.coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE))
        is TextEdit.LetterSpacing -> layer.copy(letterSpacingEm = edit.em.coerceIn(MIN_LETTER_SPACING, MAX_LETTER_SPACING))
        is TextEdit.LineHeight -> layer.copy(lineHeight = edit.multiple.coerceIn(MIN_LINE_HEIGHT, MAX_LINE_HEIGHT))
        is TextEdit.Curve -> layer.copy(curveDeg = edit.degrees.coerceIn(-MAX_CURVE, MAX_CURVE))
        is TextEdit.Align -> layer.copy(align = edit.align)
        is TextEdit.AllCaps -> layer.copy(allCaps = edit.enabled)
        is TextEdit.Bold -> layer.copy(bold = edit.enabled)
        is TextEdit.Color -> layer.copy(colorArgb = edit.argb)
        is TextEdit.Outline -> layer.copy(outline = if (edit.enabled) layer.outline ?: Stroke(Color.BLACK, DEFAULT_OUTLINE) else null)
        is TextEdit.OutlineColor -> layer.copy(outline = (layer.outline ?: Stroke(edit.argb, DEFAULT_OUTLINE)).copy(colorArgb = edit.argb))
        is TextEdit.OutlineWidth -> layer.copy(
            outline = (layer.outline ?: Stroke(Color.BLACK, edit.px)).copy(widthPx = edit.px.coerceIn(MIN_OUTLINE, MAX_OUTLINE)),
        )
        is TextEdit.Shadow -> layer.copy(shadow = if (edit.enabled) DEFAULT_SHADOW else null)
        is TextEdit.Background -> layer.copy(background = if (edit.enabled) layer.background ?: defaultBackground() else null)
        is TextEdit.BackgroundColor -> layer.copy(background = (layer.background ?: defaultBackground()).copy(colorArgb = edit.argb))
    }

    private fun defaultBackground() = TextBackground(Color.BLACK, cornerPx = 12f, paddingPx = 12f)

    fun selectFontCategory(category: FontCategory) = _uiState.update { it.copy(fontCategory = category) }

    /** Applies a font to the selected text; a Google font is downloaded first. */
    fun selectFont(fontId: String) {
        val state = _uiState.value
        val font = state.fonts.firstOrNull { it.id == fontId } ?: return
        val layerId = state.selectedText?.id ?: return
        if (font.available) {
            editText(TextEdit.Font(fontId))
            return
        }
        if (font.origin != FontOrigin.Google || state.downloadingFontId != null) return
        _uiState.update { it.copy(downloadingFontId = fontId) }
        viewModelScope.launch {
            val ok = fontRepository.download(fontId)
            _uiState.update { it.copy(downloadingFontId = null, error = if (ok) it.error else EditorError.FontDownloadFailed) }
            if (ok && _uiState.value.selectedText?.id == layerId) editText(TextEdit.Font(fontId))
        }
    }

    /** Imports a .ttf/.otf and applies it to the selected text. */
    fun importFont(uri: Uri) {
        viewModelScope.launch {
            when (val result = fontRepository.import(uri)) {
                is ImportFontResult.Success -> {
                    _uiState.update { it.copy(fontCategory = FontCategory.Mine) }
                    editText(TextEdit.Font(result.font.id))
                }
                ImportFontResult.Invalid -> _uiState.update { it.copy(error = EditorError.FontImportInvalid) }
                ImportFontResult.Failed -> _uiState.update { it.copy(error = EditorError.FontImportFailed) }
            }
        }
    }

    // endregion

    // region Images

    fun addImageFromUri(uri: Uri) = addImage { imageLoader.fromUri(uri) }

    fun addImageFromSticker(choice: StickerChoice) = addImage { imageLoader.fromFile(choice.renderedPath) }

    private fun addImage(load: suspend () -> android.graphics.Bitmap?) {
        if (!_uiState.value.canEdit) return
        viewModelScope.launch {
            val bitmap = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (bitmap == null) {
                _uiState.update { it.copy(error = EditorError.ImageLoadFailed) }
                return@launch
            }
            val longest = max(bitmap.width, bitmap.height).toFloat()
            val layer = Layer.Image(
                id = newId(),
                path = "",
                maskPath = null,
                opacity = 1f,
                x = STICKER_CENTER,
                y = STICKER_CENTER,
                scale = (DEFAULT_IMAGE_SIDE / longest).coerceIn(LayerGeometry.MIN_SCALE, LayerGeometry.MAX_SCALE),
                rotationDeg = 0f,
            )
            addLayer(layer, EditorImage(bitmap, mask = null))
        }
    }

    private fun addLayer(layer: Layer, image: EditorImage?) {
        if (!_uiState.value.canEdit) return
        editLayers { s -> s.copy(layers = s.layers + layer, images = if (image != null) s.images + (layer.id to image) else s.images) }
        _uiState.update { it.copy(selectedLayerId = layer.id, imageMaskEditing = false) }
    }

    fun setImageOpacity(opacity: Float) {
        val layer = _uiState.value.selectedImage ?: return
        val next = layer.copy(opacity = opacity.coerceIn(0f, 1f))
        if (next == layer) return
        editLayers(layer.id to "opacity") { s -> s.copy(layers = s.layers.map { if (it.id == layer.id) next else it }) }
    }

    fun setImageMaskEditing(enabled: Boolean) {
        if (enabled && _uiState.value.selectedImage == null) return
        _uiState.update { it.copy(imageMaskEditing = enabled) }
    }

    /** Runs background removal on the selected image layer. */
    fun removeImageBackground() {
        val state = _uiState.value
        val layer = state.selectedImage ?: return
        val image = state.images[layer.id] ?: return
        if (!state.canEdit || !state.segmentationSupported) return
        _uiState.update { it.copy(layerAutoBusy = true) }
        viewModelScope.launch {
            val mask = try {
                if (segmenter.ensureModel()) segmenter.segment(image.bitmap) else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            _uiState.update { it.copy(layerAutoBusy = false) }
            if (mask == null || mask.width != image.bitmap.width || mask.height != image.bitmap.height) {
                _uiState.update { it.copy(error = EditorError.LayerAutoRemoveFailed) }
                return@launch
            }
            editLayers { s ->
                val current = s.images[layer.id] ?: return@editLayers s
                s.copy(images = s.images + (layer.id to current.copy(mask = mask)))
            }
        }
    }

    /** Brings back the whole selected image (drops its mask). */
    fun restoreImageBackground() {
        val layer = _uiState.value.selectedImage ?: return
        val image = _uiState.value.images[layer.id] ?: return
        if (image.mask == null) return
        editLayers { s -> s.copy(images = s.images + (layer.id to image.copy(mask = null))) }
    }

    // endregion

    // region Effect

    fun setEffectPreset(preset: EffectPreset) {
        val next = preset.effect?.copy(keepTextSharp = currentKeepTextSharp())
        if (next == _uiState.value.effect) return
        editLayers { s -> s.copy(effect = next) }
    }

    fun editEffect(edit: EffectEdit) {
        val current = _uiState.value.effect ?: EffectPreset.Neutral.copy(keepTextSharp = currentKeepTextSharp())
        val next = when (edit) {
            is EffectEdit.Resolution -> current.copy(
                resolutionPx = edit.px.coerceIn(QualityEffects.MIN_RESOLUTION, QualityEffects.MAX_RESOLUTION),
            )
            is EffectEdit.JpegQuality -> current.copy(
                jpegQuality = edit.quality.coerceIn(QualityEffects.MIN_QUALITY, QualityEffects.MAX_QUALITY),
            )
            is EffectEdit.Saturation -> current.copy(
                saturation = edit.value.coerceIn(QualityEffects.MIN_SATURATION, QualityEffects.MAX_SATURATION),
            )
            is EffectEdit.Noise -> current.copy(noise = edit.value.coerceIn(0f, 1f))
            is EffectEdit.KeepTextSharp -> current.copy(keepTextSharp = edit.enabled)
        }
        // Slider values that change nothing are the same as "Asli".
        val normalized = next.takeUnless { QualityEffects.isIdentity(it) }
        keepTextSharp = next.keepTextSharp
        if (normalized == _uiState.value.effect) return
        val key = if (edit is EffectEdit.KeepTextSharp) null else edit::class
        editLayers(key) { s -> s.copy(effect = normalized) }
    }

    private fun currentKeepTextSharp(): Boolean = _uiState.value.effect?.keepTextSharp ?: keepTextSharp

    private fun requestPreview() {
        if (_uiState.value.effect == null) {
            if (_uiState.value.effectPreview != null) _uiState.update { it.copy(effectPreview = null) }
            return
        }
        previewRequests.value++
    }

    /** Renders the preview again when a tab change turned its zoom on or off. */
    private fun onPreviewFitChanged(previous: EditorUiState) {
        val state = _uiState.value
        if (state.effect == null || state.previewFitted == previous.previewFitted) return
        // A zoomed preview must not stay under the brush or the layer handles: they would be off.
        if (!state.previewFitted) _uiState.update { it.copy(effectPreview = null) }
        requestPreview()
    }

    private suspend fun renderPreview() {
        val state = _uiState.value
        val effect = state.effect ?: return
        val source = state.source ?: return
        val mask = state.mask ?: return
        // Copies: a stroke may keep editing the working masks while this renders.
        val baseMask = mask.copy().takeUnless { it.isFullyOpaque }
        val images = state.images.mapValues { LayerImage(it.value.bitmap, it.value.mask?.copy()) }
        val preview = try {
            withContext(renderDispatcher) {
                renderer.renderSticker(source, baseMask, state.layers, images, effect, autoFit = state.previewFitted)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        } catch (e: OutOfMemoryError) {
            return
        }
        if (_uiState.value.effect != null) _uiState.update { it.copy(effectPreview = preview) }
    }

    // endregion

    // region Animation

    private fun loadAnimation(source: StickerSource.Animated) {
        viewModelScope.launch {
            val loaded = runCatchingNonFatal {
                withContext(renderDispatcher) {
                    animationPreviewer.durationMs(source) to animationPreviewer.thumbnails(source, THUMBNAIL_COUNT)
                }
            }
            if (loaded != null) {
                val (duration, thumbnails) = loaded
                _uiState.update { state ->
                    state.copy(animation = state.animation?.copy(durationMs = maxOf(duration, 1), thumbnails = thumbnails))
                }
            }
        }
        requestEstimate()
    }

    fun editAnimation(edit: AnimationEdit) {
        val state = _uiState.value
        val timing = state.timing ?: return
        val duration = state.animation?.durationMs ?: return
        when (edit) {
            is AnimationEdit.Trim -> {
                val (start, end) = TrimMath.adjust(edit.startMs, edit.endMs, timing.trimStartMs, duration)
                if (start == timing.trimStartMs && end == timing.trimEndMs) return
                editLayers(coalesce = AnimationEdit.Trim::class) { s -> s.copy(timing = timing.copy(trimStartMs = start, trimEndMs = end)) }
            }
            is AnimationEdit.Fps -> {
                if (edit.fps == timing.fps || edit.fps !in StickerSource.Animated.FPS_CHOICES) return
                editLayers { s -> s.copy(timing = timing.copy(fps = edit.fps)) }
            }
        }
    }

    private fun requestEstimate() {
        if (_uiState.value.timing == null) return
        _uiState.update { it.copy(animation = it.animation?.copy(estimateBytes = null)) }
        estimateRequests.value++
    }

    private suspend fun estimateSize() {
        val state = _uiState.value
        val source = state.timing?.let { t -> animatedSource?.withTiming(t.trimStartMs, t.trimEndMs, t.fps) } ?: return
        val images = state.images.mapValues { LayerImage(it.value.bitmap, it.value.mask?.copy()) }
        val bytes = runCatchingNonFatal {
            withContext(renderDispatcher) { animationPreviewer.estimateBytes(source, state.layers, images, state.effect) }
        } ?: return
        _uiState.update { it.copy(animation = it.animation?.copy(estimateBytes = bytes)) }
    }

    /** Plays the trimmed clip on the canvas, or stops it. */
    fun togglePlayback() {
        if (playback != null) {
            stopPlayback()
            return
        }
        val timing = _uiState.value.timing ?: return
        val source = animatedSource?.withTiming(timing.trimStartMs, timing.trimEndMs, timing.fps) ?: return
        playingTiming = timing
        _uiState.update { it.copy(animation = it.animation?.copy(playing = true, preparing = true)) }
        playback = viewModelScope.launch {
            val frames = runCatchingNonFatal { withContext(renderDispatcher) { animationPreviewer.frames(source, MAX_PLAYBACK_FRAMES) } }
            if (frames.isNullOrEmpty()) {
                stopPlayback()
                return@launch
            }
            _uiState.update { it.copy(animation = it.animation?.copy(preparing = false)) }
            // Sparser frames for long clips are shown longer, so the clip keeps its real speed.
            val frameMs = maxOf(1L, (timing.trimEndMs - timing.trimStartMs) / frames.size)
            var index = 0
            while (true) {
                _uiState.update { it.copy(playbackFrame = frames[index]) }
                delay(frameMs)
                index = (index + 1) % frames.size
            }
        }
    }

    private fun stopPlayback() {
        playback?.cancel()
        playback = null
        playingTiming = null
        _uiState.update { it.copy(playbackFrame = null, animation = it.animation?.copy(playing = false, preparing = false)) }
    }

    private suspend fun <T> runCatchingNonFatal(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    // endregion

    // region Background removal (base image)

    fun setAutoRemove(enabled: Boolean) {
        val state = _uiState.value
        if (!state.canToggleAuto || enabled == state.autoRemove) return
        if (enabled) {
            runAutoRemove()
        } else {
            val current = state.snapshot() ?: return
            applyChange(current.copy(mask = AlphaMask.opaque(current.mask.width, current.mask.height), autoRemove = false))
        }
    }

    /** Turns "Rapatkan otomatis" on or off. Takes effect when the sticker is saved. */
    fun setAutoFit(enabled: Boolean) {
        val state = _uiState.value
        if (!state.canEdit || state.isAnimated || enabled == state.autoFit) return
        val current = state.snapshot() ?: return
        applyChange(current.copy(autoFit = enabled))
    }

    /** Retries after a failed download or segmentation. */
    fun retryAutoRemove() {
        if (_uiState.value.autoStatus == AutoRemoveStatus.Failed) runAutoRemove()
    }

    private fun runAutoRemove() {
        val source = _uiState.value.source ?: return
        _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Checking, autoErrorDetail = null) }
        viewModelScope.launch {
            // Play services errors must never take the editor down: the brush still works without it.
            val ready = try {
                segmenter.ensureModel { progress ->
                    _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Downloading(progress)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!ready) {
                val unsupported = try {
                    segmenter.availability() == SegmentationAvailability.Unsupported
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                _uiState.update {
                    it.copy(
                        autoStatus = if (unsupported) AutoRemoveStatus.Unsupported else AutoRemoveStatus.Failed,
                        autoErrorDetail = segmenter.lastError,
                    )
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
            } catch (e: OutOfMemoryError) {
                null
            }
            if (mask == null || mask.width != source.width || mask.height != source.height) {
                _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Failed, autoErrorDetail = segmenter.lastError) }
                return@launch
            }
            _uiState.update { it.copy(autoStatus = AutoRemoveStatus.Idle) }
            val current = _uiState.value.snapshot() ?: return@launch
            applyChange(current.copy(mask = mask, autoRemove = true))
        }
    }

    // endregion

    // region Brush

    fun setBrushMode(mode: BrushMode) = _uiState.update { it.copy(brush = it.brush.copy(mode = mode)) }

    fun setSmartEdge(enabled: Boolean) = _uiState.update { it.copy(brush = it.brush.copy(smartEdge = enabled)) }

    fun setSmartTolerance(tolerance: Float) = _uiState.update {
        it.copy(brush = it.brush.copy(tolerance = tolerance.coerceIn(BrushSettings.MIN_TOLERANCE, BrushSettings.MAX_TOLERANCE)))
    }

    fun setBrushRadius(radius: Float) = _uiState.update {
        it.copy(brush = it.brush.copy(radius = radius.coerceIn(BrushSettings.MIN_RADIUS, BrushSettings.MAX_RADIUS)))
    }

    fun setBrushFeather(feather: Float) = _uiState.update {
        it.copy(brush = it.brush.copy(feather = feather.coerceIn(0f, 1f)))
    }

    /** [point] is in sticker pixels. */
    fun strokeStart(point: MaskPoint) {
        val state = _uiState.value
        if (!state.canEdit || !state.brushActive) return
        val current = state.snapshot() ?: return
        val target = if (state.tab == EditorTab.Image) StrokeTarget.Image(state.selectedImage!!.id) else StrokeTarget.Base
        // Copy-on-write: the recorded snapshot keeps the old mask untouched. The revision bump
        // matters: the copy equals the original, and StateFlow would otherwise keep the old one.
        when (target) {
            StrokeTarget.Base -> {
                val working = current.mask.copy()
                history.push(current)
                _uiState.update { it.copy(mask = working, maskRevision = it.maskRevision + 1) }
            }
            is StrokeTarget.Image -> {
                val image = current.images[target.layerId] ?: return
                val working = image.mask?.copy() ?: AlphaMask.opaque(image.bitmap.width, image.bitmap.height)
                history.push(current)
                _uiState.update {
                    it.copy(images = it.images + (target.layerId to image.copy(mask = working)), maskRevision = it.maskRevision + 1)
                }
            }
        }
        coalesceKey = null
        strokeTarget = target
        lastPoint = point
        strokeGuide = guideFor(target, point)
        paint(target, null, point)
    }

    fun strokeMove(point: MaskPoint) {
        val from = lastPoint ?: return
        val target = strokeTarget ?: return
        paint(target, from, point)
        lastPoint = point
    }

    fun strokeEnd() {
        lastPoint = null
        strokeTarget = null
        strokeGuide = null
    }

    /** The smart-edge guide for a stroke starting at [point] (sticker px), or null when it is off. */
    private fun guideFor(target: StrokeTarget, point: MaskPoint): SmartEdgeGuide? {
        val state = _uiState.value
        if (!state.brush.smartEdge) return null
        val (bitmap, start) = when (target) {
            StrokeTarget.Base -> (state.source ?: return null) to point
            is StrokeTarget.Image -> {
                val layer = state.layers.firstOrNull { it.id == target.layerId } ?: return null
                val image = state.images[target.layerId] ?: return null
                image.bitmap to toImagePoint(layer, image, point)
            }
        }
        val pixels = guidePixels.getOrPut(bitmap) {
            IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        }
        return SmartEdgeGuide.at(pixels, bitmap.width, bitmap.height, start, state.brush.tolerance)
    }

    /** Sticker px → pixels of an image layer's bitmap. */
    private fun toImagePoint(layer: Layer, image: EditorImage, p: MaskPoint): MaskPoint =
        LayerGeometry.toLocal(layer, p).let { MaskPoint(it.x + image.bitmap.width / 2f, it.y + image.bitmap.height / 2f) }

    /** A second finger turned the stroke into a zoom/pan: put the mask back as it was. */
    fun strokeCancel() {
        if (lastPoint == null) return
        lastPoint = null
        strokeTarget = null
        strokeGuide = null
        val before = history.discardLast() ?: return
        show(before)
    }

    private fun paint(target: StrokeTarget, from: MaskPoint?, to: MaskPoint) {
        val state = _uiState.value
        when (target) {
            StrokeTarget.Base -> {
                val mask = state.mask ?: return
                if (from == null) {
                    BrushTool.dab(mask, to, state.brush, strokeGuide)
                } else {
                    BrushTool.line(mask, from, to, state.brush, strokeGuide)
                }
            }
            is StrokeTarget.Image -> {
                val layer = state.layers.firstOrNull { it.id == target.layerId } ?: return
                val image = state.images[target.layerId] ?: return
                val mask = image.mask ?: return
                // Sticker px → image px; the brush keeps its on-screen size.
                fun local(p: MaskPoint) = toImagePoint(layer, image, p)
                val brush = state.brush.copy(radius = state.brush.radius / layer.scale)
                if (from == null) {
                    BrushTool.dab(mask, local(to), brush, strokeGuide)
                } else {
                    BrushTool.line(mask, local(from), local(to), brush, strokeGuide)
                }
            }
        }
        _uiState.update {
            it.copy(
                maskRevision = it.maskRevision + 1,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                hasChanges = it.snapshot() != saved,
            )
        }
        requestPreview()
    }

    // endregion

    fun undo() {
        val state = _uiState.value
        val current = state.snapshot() ?: return
        if (!state.canEdit) return
        coalesceKey = null
        history.undo(current)?.let(::show)
    }

    fun redo() {
        val state = _uiState.value
        val current = state.snapshot() ?: return
        if (!state.canEdit) return
        coalesceKey = null
        history.redo(current)?.let(::show)
    }

    fun setPreview(preview: PreviewBackground) = _uiState.update { it.copy(preview = preview) }

    fun save() {
        val state = _uiState.value
        val snapshot = state.snapshot() ?: return
        if (!state.canSave) return
        coalesceKey = null
        if (snapshot == saved) {
            // A new sticker left as the picker saved it: nothing to render again.
            _uiState.update { it.copy(isNew = false) }
            viewModelScope.launch { events.send(EditorEvent.Saved) }
            return
        }
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val error = try {
                val edit = StickerEdit(
                    // A mask that keeps everything is the same as no mask.
                    mask = snapshot.mask.takeUnless { it.isFullyOpaque },
                    keepBackground = !snapshot.autoRemove,
                    layers = snapshot.layers,
                    images = snapshot.images.mapValues { LayerImage(it.value.bitmap, it.value.mask) },
                    effect = snapshot.effect,
                    timing = snapshot.timing,
                    autoFit = snapshot.autoFit,
                )
                when (val result = stickerRepository.updateSticker(stickerId, edit)) {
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
                    hasChanges = it.snapshot()?.let { s -> s != saved } ?: false,
                    isNew = it.isNew && error != null,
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

    private fun newId(): String = Ids.newId()

    companion object {
        const val STICKER_ID_ARG = "stickerId"
        const val AUTO_REMOVE_ARG = "autoRemove"

        const val DEFAULT_TEXT_FONT = "bundled:anton"
        const val DEFAULT_TEXT_SIZE = 64f
        const val MIN_TEXT_SIZE = 12f
        const val MAX_TEXT_SIZE = 200f
        const val MIN_LETTER_SPACING = -0.1f
        const val MAX_LETTER_SPACING = 0.6f
        const val DEFAULT_LINE_HEIGHT = 1.1f
        const val MIN_LINE_HEIGHT = 0.7f
        const val MAX_LINE_HEIGHT = 2f
        const val MAX_CURVE = 180f
        const val DEFAULT_OUTLINE = 5f
        const val MIN_OUTLINE = 1f
        const val MAX_OUTLINE = 16f
        const val MAX_TEXT_LENGTH = 200
        private const val STICKER_CENTER = 256f
        private const val DEFAULT_TEXT_Y = 420f

        /** New image layers start with this longest side (sticker px). */
        private const val DEFAULT_IMAGE_SIDE = 320f

        /** Touch tolerance around layers, in sticker px. */
        private const val HIT_SLOP = 12f
        private const val PREVIEW_DEBOUNCE_MS = 80L
        private const val ESTIMATE_DEBOUNCE_MS = 400L
        private const val THUMBNAIL_COUNT = 8
        private const val MAX_PLAYBACK_FRAMES = 60
        private val DEFAULT_SHADOW = Shadow(colorArgb = 0x99000000.toInt(), dx = 3f, dy = 4f, blur = 6f)
    }
}
