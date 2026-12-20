package com.ikanasinn.stikerin.core.data.repository

import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.PackWithStickersEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerPack
import com.ikanasinn.stikerin.core.model.StickerSource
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
    whatsAppIdentifier = whatsappIdentifier,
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
    autoFit = autoFit,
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
    autoFit = autoFit,
)

internal fun encodeEmojis(emojis: List<String>): String = StikerinJson.encodeToString(emojis)

internal fun PackWithStickersEntity.toModel() = PackWithStickers(
    pack = pack.toModel(),
    stickers = stickers.sortedBy { it.order }.map { it.toModel() },
)
