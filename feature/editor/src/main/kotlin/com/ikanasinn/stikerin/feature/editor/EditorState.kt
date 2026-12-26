package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import com.ikanasinn.stikerin.core.data.repository.AnimatedTiming
import com.ikanasinn.stikerin.core.fonts.FontCategory
import com.ikanasinn.stikerin.core.fonts.FontInfo
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.feature.editor.mask.BrushSettings

enum class PreviewBackground { Checker, White, Black }

/** The bottom bar of the editor. Mask is for static stickers only, Animation for animated ones. */
enum class EditorTab {
    Mask,
    Text,
    Image,
    Effect,
    Animation,
}

/** What the Animasi tab shows besides the (undoable) [AnimatedTiming]. */
data class AnimationUi(
    /** Length of the whole source. */
    val durationMs: Long,
    val thumbnails: List<Bitmap> = emptyList(),
    /** Expected file size; null while it is being computed. */
    val estimateBytes: Int? = null,
    val playing: Boolean = false,
    /** Playback frames are being prepared. */
    val preparing: Boolean = false,
)

/** The two sub-tabs of the Teks tab. */
enum class TextSubTab { Font, Style }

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
    data object ImageLoadFailed : EditorError
    data object LayerAutoRemoveFailed : EditorError
    data object FontDownloadFailed : EditorError
    data object FontImportInvalid : EditorError
    data object FontImportFailed : EditorError
}

/**
 * Pixels of an image layer while editing. [mask] is replaced (never edited) except by the
 * stroke in progress, which works on its own copy, so history snapshots stay intact.
 */
data class EditorImage(val bitmap: Bitmap, val mask: AlphaMask?)

/** A sticker from any pack that can be added as an image layer. */
data class StickerChoice(val id: String, val packName: String, val renderedPath: String)

data class EditorUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val source: Bitmap? = null,
    /** The working mask of the base image. */
    val mask: AlphaMask? = null,
    /** Changes on every pixel edit (base or layer mask), so the canvas redraws. */
    val maskRevision: Long = 0,
    /** The "Hapus otomatis" toggle. */
    val autoRemove: Boolean = false,
    /** The "Rapatkan otomatis" toggle: the saved sticker is zoomed to its content. */
    val autoFit: Boolean = true,
    val autoStatus: AutoRemoveStatus = AutoRemoveStatus.Idle,
    /** Technical reason for Failed/Unsupported, shown small so the user can report it. */
    val autoErrorDetail: String? = null,
    val brush: BrushSettings = BrushSettings(),
    val preview: PreviewBackground = PreviewBackground.Checker,
    val tab: EditorTab = EditorTab.Mask,
    val textSubTab: TextSubTab = TextSubTab.Font,
    /** Bottom to top. */
    val layers: List<Layer> = emptyList(),
    val images: Map<String, EditorImage> = emptyMap(),
    val selectedLayerId: String? = null,
    /** Gambar tab: one finger paints the selected image's mask instead of moving it. */
    val imageMaskEditing: Boolean = false,
    /** Background removal on the selected image layer is running. */
    val layerAutoBusy: Boolean = false,
    val effect: QualityEffect? = null,
    /** The full render shown while an effect is on (effects are too slow to draw live). */
    val effectPreview: Bitmap? = null,
    val fonts: List<FontInfo> = emptyList(),
    val fontCategory: FontCategory = FontCategory.Display,
    val downloadingFontId: String? = null,
    val fontDownloadsSupported: Boolean = true,
    val stickerChoices: List<StickerChoice> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val hasChanges: Boolean = false,
    /** Fresh from the picker: Simpan confirms the sticker even when nothing was edited. */
    val isNew: Boolean = false,
    val saving: Boolean = false,
    val confirmDiscard: Boolean = false,
    val error: EditorError? = null,
    /** Trim and fps of an animated sticker; null for a static one. */
    val timing: AnimatedTiming? = null,
    val animation: AnimationUi? = null,
    /** The frame shown while the clip plays, instead of [source]. */
    val playbackFrame: Bitmap? = null,
) {
    val isAnimated: Boolean get() = timing != null

    /**
     * True when [effectPreview] is zoomed to the content like the saved sticker. Only on the Efek
     * tab: on the others, touches must land on the pixels that are drawn.
     */
    val previewFitted: Boolean get() = tab == EditorTab.Effect && autoFit && !isAnimated

    /** Animated stickers keep their background, so they have no Mask tab; static ones no Animasi tab. */
    fun isTabEnabled(tab: EditorTab): Boolean = when (tab) {
        EditorTab.Mask -> !isAnimated
        EditorTab.Animation -> isAnimated
        else -> true
    }

    val autoBusy: Boolean
        get() = autoStatus is AutoRemoveStatus.Checking ||
            autoStatus is AutoRemoveStatus.Downloading ||
            autoStatus is AutoRemoveStatus.Running

    /** Editing is locked while saving or while background removal runs. */
    val canEdit: Boolean get() = mask != null && !saving && !autoBusy && !layerAutoBusy
    val canToggleAuto: Boolean get() = canEdit && !isAnimated && autoStatus != AutoRemoveStatus.Unsupported
    val canSave: Boolean get() = canEdit && (hasChanges || isNew)

    val selectedLayer: Layer? get() = layers.firstOrNull { it.id == selectedLayerId }
    val selectedText: Layer.Text? get() = selectedLayer as? Layer.Text
    val selectedImage: Layer.Image? get() = selectedLayer as? Layer.Image
    val segmentationSupported: Boolean get() = autoStatus != AutoRemoveStatus.Unsupported

    /** True when one finger paints (Mask tab, or the Gambar tab with mask editing on). */
    val brushActive: Boolean
        get() = tab == EditorTab.Mask || (tab == EditorTab.Image && imageMaskEditing && selectedImage != null)

    /** The image layer whose mask is being painted, if any. */
    val liveImageId: String? get() = if (tab == EditorTab.Image && imageMaskEditing) selectedImage?.id else null
}

sealed interface EditorEvent {
    data object Saved : EditorEvent
    data object Close : EditorEvent
}

/** One change to the selected text layer. */
sealed interface TextEdit {
    data class Content(val text: String) : TextEdit
    data class Font(val fontId: String) : TextEdit
    data class Size(val size: Float) : TextEdit
    data class LetterSpacing(val em: Float) : TextEdit
    data class LineHeight(val multiple: Float) : TextEdit
    data class Curve(val degrees: Float) : TextEdit
    data class Align(val align: com.ikanasinn.stikerin.core.model.TextAlign) : TextEdit
    data class AllCaps(val enabled: Boolean) : TextEdit
    data class Bold(val enabled: Boolean) : TextEdit
    data class Color(val argb: Int) : TextEdit
    data class Outline(val enabled: Boolean) : TextEdit
    data class OutlineColor(val argb: Int) : TextEdit
    data class OutlineWidth(val px: Float) : TextEdit
    data class Shadow(val enabled: Boolean) : TextEdit
    data class Background(val enabled: Boolean) : TextEdit
    data class BackgroundColor(val argb: Int) : TextEdit
}

/** One change to the quality effect. */
sealed interface EffectEdit {
    data class Resolution(val px: Int) : EffectEdit
    data class JpegQuality(val quality: Int) : EffectEdit
    data class Saturation(val value: Float) : EffectEdit
    data class Noise(val value: Float) : EffectEdit
    data class KeepTextSharp(val enabled: Boolean) : EffectEdit
}

/** One change to the timing of an animated sticker. */
sealed interface AnimationEdit {
    /** A trim handle moved; [startMs]/[endMs] are where the handles are now. */
    data class Trim(val startMs: Long, val endMs: Long) : AnimationEdit
    data class Fps(val fps: Int) : AnimationEdit
}
