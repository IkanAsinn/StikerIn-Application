package id.stikerin.core.data.repository

import id.stikerin.core.database.entity.PackEntity
import id.stikerin.core.database.entity.PackWithStickersEntity
import id.stikerin.core.database.entity.StickerEntity
import id.stikerin.core.model.Layer
import id.stikerin.core.model.PackWithStickers
import id.stikerin.core.model.QualityEffect
import id.stikerin.core.model.Sticker
import id.stikerin.core.model.StickerPack
import id.stikerin.core.model.StickerSource
import kotlinx.serialization.json.Json

internal val StikerinJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal fun PackEntity.toModel() = StickerPack(
    id = id,
    name = name,
    author = author,
    isAnimated = isAnimated,
    trayIconPath = trayIconPath,
    version = version,
)

internal fun StickerEntity.toModel() = Sticker(
    id = id,
    packId = packId,
    order = order,
    source = StikerinJson.decodeFromString<StickerSource>(sourceJson),
    maskPath = maskPath,
    keepBackground = keepBackground,
    layers = StikerinJson.decodeFromString<List<Layer>>(layersJson),
    emojis = StikerinJson.decodeFromString<List<String>>(emojisJson),
    effect = effectJson?.let { StikerinJson.decodeFromString<QualityEffect>(it) },
    renderedPath = renderedPath,
)

internal fun Sticker.toEntity(createdAt: Long) = StickerEntity(
    id = id,
    packId = packId,
    order = order,
    sourceJson = StikerinJson.encodeToString<StickerSource>(source),
    maskPath = maskPath,
    keepBackground = keepBackground,
    layersJson = StikerinJson.encodeToString<List<Layer>>(layers),
    emojisJson = encodeEmojis(emojis),
    effectJson = effect?.let { StikerinJson.encodeToString(it) },
    renderedPath = renderedPath,
    createdAt = createdAt,
)

internal fun encodeEmojis(emojis: List<String>): String = StikerinJson.encodeToString(emojis)

internal fun PackWithStickersEntity.toModel() = PackWithStickers(
    pack = pack.toModel(),
    stickers = stickers.sortedBy { it.order }.map { it.toModel() },
)
