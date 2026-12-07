package com.ikanasinn.stikerin.core.sync.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The envelope of every API response. */
@Serializable
internal data class ApiEnvelope<T>(
    val success: Boolean = false,
    val message: String? = null,
    val errors: List<String> = emptyList(),
    val data: T? = null,
)

@Serializable
data class UserDto(
    val id: String,
    val quotaBytes: Long,
    val usedBytes: Long,
)

@Serializable
data class PackChangesDto(
    val packs: List<PackDto>,
    val nextSince: String,
)

@Serializable
data class PackDto(
    val id: String,
    val name: String,
    val author: String,
    val isAnimated: Boolean,
    val trayFileId: String? = null,
    val version: Int,
    val utcDeletedDate: String? = null,
    val stickers: List<StickerDto> = emptyList(),
)

@Serializable
data class StickerDto(
    val id: String,
    val emojis: List<String>,
    val keepBackground: Boolean,
    val sourceKind: String,
    val sourceFileId: String?,
    val maskFileId: String? = null,
    val trimStartMs: Int? = null,
    val trimEndMs: Int? = null,
    val sourceOptions: JsonObject? = null,
    val effect: JsonElement? = null,
    val layers: JsonArray = JsonArray(emptyList()),
)

/** Body of POST /packs (without [baseVersion]) and PUT /packs/{id} (with it). */
@Serializable
data class SavePackDto(
    val id: String,
    val name: String,
    val author: String,
    val isAnimated: Boolean,
    val trayFileId: String?,
    val stickers: List<StickerDto>,
    val baseVersion: Int? = null,
)

@Serializable
data class UploadRequestDto(
    val kind: String,
    val sizeBytes: Long,
    val sha256: String,
)

@Serializable
data class FileDto(
    val id: String,
    val sizeBytes: Long,
    val sha256: String,
)

@Serializable
data class UploadDto(
    val file: FileDto,
    val alreadyUploaded: Boolean,
    val uploadUrl: String? = null,
)

@Serializable
data class DownloadDto(
    val file: FileDto,
    val downloadUrl: String,
)

/** Values of `kind` for uploaded files. */
object FileKinds {
    const val SOURCE = "source"
    const val MASK = "mask"
    const val LAYER_IMAGE = "layer_image"
    const val FONT = "font"
    const val TRAY = "tray"
}

/** Values of `sourceKind`. */
object SourceKinds {
    const val IMAGE = "image"
    const val GIF = "gif"
    const val VIDEO = "video"
}
