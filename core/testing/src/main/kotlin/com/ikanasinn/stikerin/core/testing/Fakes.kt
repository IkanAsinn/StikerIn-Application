package com.ikanasinn.stikerin.core.testing

import android.graphics.Bitmap
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.data.repository.StickerRepository
import com.ikanasinn.stikerin.core.data.repository.UserPreferencesRepository
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerPack
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.whatsapp.AddToWhatsAppAction
import com.ikanasinn.stikerin.core.whatsapp.PackChecker
import com.ikanasinn.stikerin.core.whatsapp.PackIssue
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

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

    override suspend fun createPack(name: String, author: String): StickerPack {
        val pack = StickerPack("new-${nextId++}", name, author, false, null, 1)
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
    override fun getPackBlocking(id: String): PackWithStickers? = packs.value.find { it.pack.id == id }

    fun edit(id: String, transform: (PackWithStickers) -> PackWithStickers) =
        packs.update { list -> list.map { if (it.pack.id == id) transform(it) else it } }
}

class FakeStickerRepository(private val packs: FakePackRepository) : StickerRepository {
    val added = mutableListOf<Triple<String, Bitmap, List<String>>>()
    var addResult: AddStickerResult? = null
    /** When set, [addStaticSticker] throws it (e.g. an IOException for a full disk). */
    var addError: Throwable? = null

    override suspend fun addStaticSticker(packId: String, image: Bitmap, emojis: List<String>): AddStickerResult {
        added += Triple(packId, image, emojis)
        addError?.let { throw it }
        addResult?.let { return it }
        val sticker = testSticker("s${added.size}", packId, emojis = emojis)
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
