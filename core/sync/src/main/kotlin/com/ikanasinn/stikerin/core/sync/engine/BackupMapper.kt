package com.ikanasinn.stikerin.core.sync.engine

import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.BackupSticker
import com.ikanasinn.stikerin.core.data.sync.RestoreException
import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.sync.api.PackDto
import com.ikanasinn.stikerin.core.sync.api.SavePackDto
import com.ikanasinn.stikerin.core.sync.api.SourceKinds
import com.ikanasinn.stikerin.core.sync.api.StickerDto
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive

/**
 * Translates between packs on the phone and the API's JSON.
 *
 * On the phone, image layers point to local files with `path` / `maskPath`. On the server they
 * point to uploaded files with `fileId` / `maskFileId`, and a text layer with an imported font
 * carries the font file as `fontFileId` (plus its `fontName`). Everything else in a layer is
 * stored as the app writes it.
 */
internal object BackupMapper {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Extra layer keys that exist only on the server. */
    const val FILE_ID = "fileId"
    const val MASK_FILE_ID = "maskFileId"
    const val FONT_FILE_ID = "fontFileId"
    const val FONT_NAME = "fontName"
    private const val PATH = "path"
    private const val MASK_PATH = "maskPath"
    private const val TYPE = "type"
    private const val FONT_ID = "fontId"
    private const val TYPE_IMAGE = "image"
    private const val TYPE_TEXT = "text"

    /**
     * fps and crop of a GIF or video, kept in the sticker's `sourceOptions`. A static sticker
     * stores [autoFit] there, and only when it is off: the default needs no entry, so existing
     * backups read the same on every version.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class SourceOptions(
        val fps: Int? = null,
        val crop: CropState? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val autoFit: Boolean? = null,
    )

    /** Files of a local pack that have to be on the server, by local path. */
    data class FileUse(val path: String, val kind: String)

    /**
     * Builds the API body of [pack]. [fileId] gives the server id of an uploaded local file, or
     * null when it is missing on the phone; [font] the file id and name of an imported font.
     * Stickers whose source is missing are left out; so are image layers whose file is missing.
     */
    fun toSaveDto(
        pack: BackupPack,
        baseVersion: Int?,
        fileId: (String) -> String?,
        font: (String) -> ImportedFontRef?,
    ): SavePackDto = SavePackDto(
        id = pack.id,
        name = pack.name,
        author = pack.author,
        isAnimated = pack.isAnimated,
        trayFileId = pack.trayPath?.let(fileId),
        stickers = pack.stickers.mapNotNull { sticker -> toStickerDto(sticker, fileId, font) },
        baseVersion = baseVersion,
    )

    private fun toStickerDto(
        sticker: BackupSticker,
        fileId: (String) -> String?,
        font: (String) -> ImportedFontRef?,
    ): StickerDto? {
        val source = sticker.source
        val sourceFileId = fileId(source.path()) ?: return null
        val animated = source as? StickerSource.Animated
        return StickerDto(
            id = sticker.id,
            emojis = sticker.emojis,
            keepBackground = sticker.keepBackground,
            sourceKind = when (source) {
                is StickerSource.Image -> SourceKinds.IMAGE
                is StickerSource.Gif -> SourceKinds.GIF
                is StickerSource.Video -> SourceKinds.VIDEO
            },
            sourceFileId = sourceFileId,
            maskFileId = sticker.maskPath?.let(fileId),
            trimStartMs = animated?.trimStartMs?.toInt(),
            trimEndMs = animated?.trimEndMs?.toInt(),
            sourceOptions = sourceOptions(sticker, animated),
            effect = sticker.effect?.let { json.encodeToJsonElement(it) },
            layers = JsonArray(sticker.layers.mapNotNull { layer -> toLayerJson(layer, fileId, font) }),
        )
    }

    /** A GIF or video stores fps and crop. A static sticker stores only "autoFit": false. */
    private fun sourceOptions(sticker: BackupSticker, animated: StickerSource.Animated?): JsonObject? {
        val options = when {
            animated != null -> SourceOptions(fps = animated.fps, crop = animated.crop)
            !sticker.autoFit -> SourceOptions(autoFit = false)
            else -> return null
        }
        return json.encodeToJsonElement(options) as JsonObject
    }

    private fun toLayerJson(
        layer: Layer,
        fileId: (String) -> String?,
        font: (String) -> ImportedFontRef?,
    ): JsonElement? {
        val element = json.encodeToJsonElement<Layer>(layer) as JsonObject
        val fields = element.toMutableMap()
        when (layer) {
            is Layer.Image -> {
                fields.remove(PATH)
                fields.remove(MASK_PATH)
                fields[FILE_ID] = JsonPrimitive(fileId(layer.path) ?: return null)
                layer.maskPath?.let(fileId)?.let { fields[MASK_FILE_ID] = JsonPrimitive(it) }
            }
            is Layer.Text -> font(layer.fontId)?.let { ref ->
                fields[FONT_FILE_ID] = JsonPrimitive(ref.fileId)
                fields[FONT_NAME] = JsonPrimitive(ref.name)
            }
        }
        return JsonObject(fields)
    }

    /** Every file a server pack points to, so they can be downloaded before [toBackupPack]. */
    fun fileIds(pack: PackDto): Set<String> = buildSet {
        pack.trayFileId?.let(::add)
        pack.stickers.forEach { sticker ->
            sticker.sourceFileId?.let(::add)
            sticker.maskFileId?.let(::add)
            sticker.layers.forEach { layer ->
                val fields = layer as? JsonObject ?: return@forEach
                listOf(FILE_ID, MASK_FILE_ID, FONT_FILE_ID).forEach { key -> fields.string(key)?.let(::add) }
            }
        }
    }

    /** Imported fonts a server pack uses: font id to (file id, name). */
    fun fonts(pack: PackDto): Map<String, ImportedFontRef> = buildMap {
        pack.stickers.flatMap { it.layers }.forEach { layer ->
            val fields = layer as? JsonObject ?: return@forEach
            if (fields.string(TYPE) != TYPE_TEXT) return@forEach
            val fontId = fields.string(FONT_ID) ?: return@forEach
            val fileId = fields.string(FONT_FILE_ID) ?: return@forEach
            put(fontId, ImportedFontRef(fileId, fields.string(FONT_NAME).orEmpty()))
        }
    }

    /** Google fonts a server pack uses (they are downloaded again on this phone). */
    fun fontIds(pack: PackDto): Set<String> = pack.stickers.flatMap { it.layers }.mapNotNull { layer ->
        (layer as? JsonObject)?.takeIf { it.string(TYPE) == TYPE_TEXT }?.string(FONT_ID)
    }.toSet()

    /**
     * The local form of a server pack, with every file id replaced by the path of its downloaded
     * copy from [files]. Returns null when a file the pack needs was not downloaded. Throws
     * [RestoreException] when the pack's sourceOptions or effect cannot be read (e.g. written by
     * a newer app): applying it without them would lose them on the next push.
     */
    fun toBackupPack(pack: PackDto, files: Map<String, String>): BackupPack? {
        val stickers = pack.stickers.map { dto ->
            val sourcePath = dto.sourceFileId?.let(files::get) ?: return null
            val options = dto.sourceOptions?.let { decode<SourceOptions>(pack.id, it) } ?: SourceOptions()
            val fps = options.fps ?: StickerSource.Animated.DEFAULT_FPS
            val crop = options.crop ?: CropState()
            val start = (dto.trimStartMs ?: 0).toLong()
            val end = (dto.trimEndMs ?: 0).toLong()
            val source = when (dto.sourceKind) {
                SourceKinds.GIF -> StickerSource.Gif(sourcePath, start, end, fps, crop)
                SourceKinds.VIDEO -> StickerSource.Video(sourcePath, start, end, fps, crop)
                else -> StickerSource.Image(sourcePath)
            }
            BackupSticker(
                id = dto.id,
                emojis = dto.emojis,
                keepBackground = dto.keepBackground,
                source = source,
                maskPath = dto.maskFileId?.let { files[it] ?: return null },
                layers = dto.layers.mapNotNull { toLayer(it, files) },
                effect = dto.effect?.takeIf { it is JsonObject }?.let { decode<QualityEffect>(pack.id, it) },
                autoFit = options.autoFit ?: true,
            )
        }
        return BackupPack(
            id = pack.id,
            name = pack.name,
            author = pack.author,
            isAnimated = pack.isAnimated,
            trayPath = pack.trayFileId?.let(files::get),
            stickers = stickers,
        )
    }

    private inline fun <reified T> decode(packId: String, element: JsonElement): T = try {
        json.decodeFromJsonElement<T>(element)
    } catch (e: SerializationException) {
        throw RestoreException("Pack $packId has data this app cannot read", e)
    } catch (e: IllegalArgumentException) {
        throw RestoreException("Pack $packId has data this app cannot read", e)
    }

    /** A layer this app cannot read (e.g. from a newer version) is left out. */
    private fun toLayer(element: JsonElement, files: Map<String, String>): Layer? {
        val fields = (element as? JsonObject)?.toMutableMap() ?: return null
        if (fields[TYPE]?.jsonPrimitive?.contentOrNull == TYPE_IMAGE) {
            val path = fields.string(FILE_ID)?.let(files::get) ?: return null
            fields[PATH] = JsonPrimitive(path)
            fields.string(MASK_FILE_ID)?.let(files::get)?.let { fields[MASK_PATH] = JsonPrimitive(it) }
        }
        listOf(FILE_ID, MASK_FILE_ID, FONT_FILE_ID, FONT_NAME).forEach(fields::remove)
        return runCatching { json.decodeFromJsonElement<Layer>(JsonObject(fields)) }.getOrNull()
    }

    private fun Map<String, JsonElement>.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun StickerSource.path(): String = when (this) {
        is StickerSource.Image -> path
        is StickerSource.Animated -> path
    }
}

/** An imported font as the server knows it. */
data class ImportedFontRef(val fileId: String, val name: String)
