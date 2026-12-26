package com.ikanasinn.stikerin.core.testing

import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import com.ikanasinn.stikerin.core.data.render.LayerImage
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.EditableSticker
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.data.repository.StickerEdit
import com.ikanasinn.stikerin.core.data.repository.StickerRepository
import com.ikanasinn.stikerin.core.data.repository.UpdateStickerResult
import com.ikanasinn.stikerin.core.data.repository.UserPreferencesRepository
import com.ikanasinn.stikerin.core.fonts.FontCategory
import com.ikanasinn.stikerin.core.fonts.FontIds
import com.ikanasinn.stikerin.core.fonts.FontInfo
import com.ikanasinn.stikerin.core.fonts.FontOrigin
import com.ikanasinn.stikerin.core.fonts.FontRepository
import com.ikanasinn.stikerin.core.fonts.ImportFontResult
import com.ikanasinn.stikerin.core.fonts.ImportedFont
import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerPack
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.core.segmentation.SegmentationAvailability
import com.ikanasinn.stikerin.core.segmentation.SubjectSegmenterGateway
import com.ikanasinn.stikerin.core.whatsapp.AddToWhatsAppAction
import com.ikanasinn.stikerin.core.whatsapp.PackChecker
import com.ikanasinn.stikerin.core.whatsapp.PackIssue
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppGateway
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.File

fun testPack(id: String = "p1", name: String = "Kucing Kos", version: Int = 1) = StickerPack(
    id = id, name = name, author = "Saya", isAnimated = false, trayIconPath = "/tray.png", version = version,
)

fun testSticker(id: String, packId: String = "p1", order: Int = 0, emojis: List<String> = listOf("😀")) = Sticker(
    id = id,
    packId = packId,
    order = order,
    source = StickerSource.Image("/src_$id.png"),
    maskPath = null,
    keepBackground = true,
    layers = emptyList(),
    emojis = emojis,
    effect = null,
    renderedPath = "/$id.webp",
)

class FakePackRepository(initial: List<PackWithStickers> = emptyList()) : PackRepository {
    val packs = MutableStateFlow(initial)
    val trayRequests = mutableListOf<Pair<String, String>>()
    var trayResult = true
    private var nextId = 1

    override fun observePacks(): Flow<List<PackWithStickers>> = packs
    override fun observePack(id: String): Flow<PackWithStickers?> = packs.map { list -> list.find { it.pack.id == id } }

    override suspend fun createPack(name: String, author: String, isAnimated: Boolean): StickerPack {
        val pack = StickerPack("new-${nextId++}", name, author, isAnimated, null, 1)
        packs.update { it + PackWithStickers(pack, emptyList()) }
        return pack
    }

    override suspend fun updatePackInfo(id: String, name: String, author: String) = edit(id) {
        it.copy(pack = it.pack.copy(name = name, author = author, version = it.pack.version + 1))
    }

    override suspend fun deletePack(id: String) = packs.update { list -> list.filterNot { it.pack.id == id } }

    override suspend fun setTrayIconFromSticker(packId: String, stickerId: String): Boolean {
        trayRequests += packId to stickerId
        return trayResult
    }

    override fun getPacksBlocking(): List<PackWithStickers> = packs.value
    override fun getPackByWhatsAppIdBlocking(identifier: String): PackWithStickers? =
        packs.value.find { it.pack.whatsAppId == identifier }

    fun edit(id: String, transform: (PackWithStickers) -> PackWithStickers) =
        packs.update { list -> list.map { if (it.pack.id == id) transform(it) else it } }
}

class FakeStickerRepository(private val packs: FakePackRepository) : StickerRepository {
    val added = mutableListOf<Triple<String, Bitmap, List<String>>>()
    var addResult: AddStickerResult? = null
    /** When set, [addStaticSticker] throws it (e.g. an IOException for a full disk). */
    var addError: Throwable? = null
    /** When set, [addStaticSticker] suspends until it completes, to observe an in-progress save. */
    var addGate: CompletableDeferred<Unit>? = null

    override suspend fun addStaticSticker(packId: String, image: Bitmap, emojis: List<String>): AddStickerResult {
        added += Triple(packId, image, emojis)
        addGate?.await()
        addError?.let { throw it }
        addResult?.let { return it }
        val sticker = testSticker("s${added.size}", packId, emojis = emojis)
        packs.edit(packId) { it.copy(stickers = it.stickers + sticker) }
        return AddStickerResult.Success(sticker)
    }

    /** Animated additions: pack id, file, isGif, crop. */
    val addedAnimated = mutableListOf<AnimatedAddition>()

    data class AnimatedAddition(val packId: String, val file: File, val isGif: Boolean, val crop: CropState, val emojis: List<String>)

    override suspend fun addAnimatedSticker(
        packId: String,
        file: File,
        isGif: Boolean,
        crop: CropState,
        emojis: List<String>,
    ): AddStickerResult {
        addedAnimated += AnimatedAddition(packId, file, isGif, crop, emojis)
        addError?.let { throw it }
        addResult?.let { return it }
        val source = if (isGif) {
            StickerSource.Gif(file.path, 0, 4_000, crop = crop)
        } else {
            StickerSource.Video(file.path, 0, 4_000, crop = crop)
        }
        val sticker = testSticker("a${addedAnimated.size}", packId, emojis = emojis).copy(source = source)
        packs.edit(packId) { it.copy(stickers = it.stickers + sticker) }
        return AddStickerResult.Success(sticker)
    }

    override suspend fun updateEmojis(stickerId: String, emojis: List<String>) = editSticker(stickerId) {
        it.copy(emojis = emojis)
    }

    override suspend fun deleteSticker(stickerId: String) = packs.packs.update { list ->
        list.map { p -> p.copy(stickers = p.stickers.filterNot { it.id == stickerId }) }
    }

    override suspend fun reorder(packId: String, orderedIds: List<String>) = packs.edit(packId) { p ->
        val byId = p.stickers.associateBy { it.id }
        p.copy(stickers = orderedIds.mapIndexed { i, id -> byId.getValue(id).copy(order = i) })
    }

    /** Sources for [getEditable], by sticker id (a sticker without one is "missing"). */
    val sources = mutableMapOf<String, Bitmap>()
    val masks = mutableMapOf<String, AlphaMask>()
    val images = mutableMapOf<String, Map<String, LayerImage>>()

    /** Every saved edit (sticker id to edit), oldest first. */
    val updates = mutableListOf<Pair<String, StickerEdit>>()
    var updateResult: UpdateStickerResult? = null
    var updateError: Throwable? = null

    /** When set, [updateSticker] suspends until it completes, to observe an in-progress save. */
    var updateGate: CompletableDeferred<Unit>? = null

    override suspend fun getEditable(stickerId: String): EditableSticker? {
        val sticker = packs.packs.value.flatMap { it.stickers }.find { it.id == stickerId } ?: return null
        val source = sources[stickerId] ?: return null
        return EditableSticker(sticker, source, masks[stickerId]?.copy(), images[stickerId].orEmpty())
    }

    override suspend fun updateSticker(stickerId: String, edit: StickerEdit): UpdateStickerResult {
        val mask = edit.mask
        updates += stickerId to StickerEdit(
            mask?.copy(),
            edit.keepBackground,
            edit.layers,
            edit.images.mapValues { LayerImage(it.value.bitmap, it.value.mask?.copy()) },
            edit.effect,
            edit.timing,
            edit.autoFit,
        )
        updateGate?.await()
        updateError?.let { throw it }
        updateResult?.let { return it }
        if (mask == null) masks.remove(stickerId) else masks[stickerId] = mask.copy()
        images[stickerId] = edit.images
        val path = mask?.let { "/fake/mask_$stickerId.png" }
        editSticker(stickerId) {
            val source = when (val src = it.source) {
                is StickerSource.Animated -> edit.timing?.let { t -> src.withTiming(t.trimStartMs, t.trimEndMs, t.fps) } ?: src
                else -> src
            }
            it.copy(source = source, maskPath = path, keepBackground = edit.keepBackground, layers = edit.layers, effect = edit.effect, autoFit = edit.autoFit)
        }
        val sticker = packs.packs.value.flatMap { it.stickers }.find { it.id == stickerId }
            ?: return UpdateStickerResult.NotFound
        return UpdateStickerResult.Success(sticker)
    }

    private fun editSticker(id: String, transform: (Sticker) -> Sticker) = packs.packs.update { list ->
        list.map { p -> p.copy(stickers = p.stickers.map { if (it.id == id) transform(it) else it }) }
    }
}

class FakeUserPreferences(initial: String? = null) : UserPreferencesRepository {
    private val state = MutableStateFlow(initial)
    override val authorName: Flow<String?> = state
    override suspend fun setAuthorName(name: String) {
        state.value = name
    }
}

class FakeWhatsApp : WhatsAppGateway {
    var installed = true
    val addedPacks = mutableSetOf<String>()
    var nextAction: AddToWhatsAppAction = AddToWhatsAppAction.NotInstalled
    val notified = mutableListOf<String>()

    override fun isAnyWhatsAppInstalled() = installed
    override fun isPackAdded(packId: String) = packId in addedPacks
    override fun prepareAdd(packId: String, packName: String) = nextAction
    override fun notifyPackChanged(packId: String) {
        notified += packId
    }
}

class FakePackChecker(var issues: List<PackIssue> = emptyList()) : PackChecker {
    override fun check(pack: PackWithStickers): List<PackIssue> = issues
}

class FakeSegmenter(
    var availability: SegmentationAvailability = SegmentationAvailability.Ready,
) : SubjectSegmenterGateway {
    /** Returned by [segment]; null simulates a failed segmentation. Defaults to "keep left half". */
    var result: ((Bitmap) -> AlphaMask?)? = { b ->
        AlphaMask(b.width, b.height).apply { for (y in 0 until height) for (x in 0 until width / 2) this[x, y] = 255 }
    }
    var downloadSucceeds = true
    val downloadProgress = listOf(0.25f, 1f)
    var segmentCalls = 0
    var downloads = 0

    override suspend fun availability(): SegmentationAvailability = availability

    /** When set, [ensureModel] throws it, like a Play services call failing on a real phone. */
    var ensureError: Exception? = null

    override var lastError: String? = null

    override suspend fun ensureModel(onProgress: (Float?) -> Unit): Boolean = ensureError?.let {
        lastError = "download: ${it.message}"
        throw it
    } ?: when (availability) {
        SegmentationAvailability.Ready -> true
        SegmentationAvailability.Unsupported -> false
        SegmentationAvailability.NeedsDownload -> {
            downloads++
            downloadProgress.forEach(onProgress)
            if (downloadSucceeds) availability = SegmentationAvailability.Ready
            downloadSucceeds
        }
    }

    override suspend fun segment(bitmap: Bitmap): AlphaMask? {
        segmentCalls++
        return result?.invoke(bitmap)
    }
}

class FakeFontRepository(
    initial: List<FontInfo> = listOf(
        FontInfo(FontIds.DEFAULT, "Inter", FontCategory.Sans, FontOrigin.Bundled, available = true),
        FontInfo("bundled:anton", "Anton", FontCategory.Display, FontOrigin.Bundled, available = true),
        FontInfo(FontIds.google("Oswald"), "Oswald", FontCategory.Display, FontOrigin.Google, available = false),
    ),
) : FontRepository {
    private val state = MutableStateFlow(initial)
    override val fonts: StateFlow<List<FontInfo>> = state
    override var downloadsSupported: Boolean = true
    var downloadSucceeds = true
    var importResult: ImportFontResult? = null
    val downloads = mutableListOf<String>()

    override fun resolve(fontId: String): Typeface = Typeface.DEFAULT

    override suspend fun download(fontId: String): Boolean {
        downloads += fontId
        if (!downloadSucceeds) return false
        state.update { list -> list.map { if (it.id == fontId) it.copy(available = true) else it } }
        return true
    }

    override suspend fun import(uri: Uri): ImportFontResult {
        val result = importResult ?: ImportFontResult.Success(
            FontInfo(FontIds.imported("x"), "Mine", FontCategory.Mine, FontOrigin.Imported, available = true),
        )
        if (result is ImportFontResult.Success) state.update { it + result.font }
        return result
    }

    /** Imported fonts by id, for the backup. */
    val imported = mutableMapOf<String, ImportedFont>()
    val restored = mutableMapOf<String, ByteArray>()

    override fun importedFont(fontId: String): ImportedFont? = imported[fontId]

    override suspend fun restoreImported(fontId: String, name: String, bytes: ByteArray): Boolean {
        restored[fontId] = bytes
        return true
    }
}
