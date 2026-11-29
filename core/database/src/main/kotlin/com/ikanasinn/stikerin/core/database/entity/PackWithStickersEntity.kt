package com.ikanasinn.stikerin.core.database.entity

import androidx.room.Embedded
import androidx.room.Relation

data class PackWithStickersEntity(
    @Embedded val pack: PackEntity,
    @Relation(parentColumn = "id", entityColumn = "pack_id")
    val stickers: List<StickerEntity>,
)
