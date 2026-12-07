package com.ikanasinn.stikerin.core.data

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.AddStickerResult
import com.ikanasinn.stikerin.core.data.repository.LegacyIdMigration
import com.ikanasinn.stikerin.core.data.repository.toEntity
import com.ikanasinn.stikerin.core.database.RoomTransactionRunner
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerSource
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LegacyIdMigrationTest : RepositoryTestBase() {

    private fun migration() = LegacyIdMigration(db.packDao(), db.stickerDao(), fileStore, RoomTransactionRunner(db), io)

    @Test
    fun legacyPack_getsUuidV7IdsAndKeepsItsWhatsAppIdentifier() = runTest(dispatcher) {
        insertLegacyPack()

        assertThat(migration().run()).isEqualTo(1)

        val pack = db.packDao().getAll().single()
        assertThat(Ids.isUuidV7(pack.id)).isTrue()
        assertThat(pack.whatsappIdentifier).isEqualTo(LEGACY_PACK)
        assertThat(pack.name).isEqualTo("Kucing")
        assertThat(pack.version).isEqualTo(4)
        assertThat(pack.syncedVersion).isNull()
        assertThat(pack.remoteVersion).isNull()

        val sticker = db.stickerDao().getForPack(pack.id).single()
        assertThat(Ids.isUuidV7(sticker.id)).isTrue()
        assertThat(pack.trayStickerId).isEqualTo(sticker.id)
        assertThat(File(pack.trayIconPath!!).parentFile).isEqualTo(fileStore.packDir(pack.id))

        val model = packs.getPackByWhatsAppIdBlocking(LEGACY_PACK)!!
        assertThat(model.pack.id).isEqualTo(pack.id)
        assertThat(model.pack.whatsAppId).isEqualTo(LEGACY_PACK)
        val migrated = model.stickers.single()
        val layer = migrated.layers.single() as Layer.Image
        assertThat(Ids.isUuidV7(layer.id)).isTrue()
        assertThat(File(layer.path).isFile).isTrue()
        assertThat(File(layer.path).name).contains(layer.id)
        assertThat(File((migrated.source as StickerSource.Image).path).isFile).isTrue()
        assertThat(File(migrated.renderedPath!!).isFile).isTrue()
        assertThat(File(migrated.renderedPath!!).readBytes()).isEqualTo(WEBP)

        assertThat(fileStore.packDir(LEGACY_PACK).exists()).isFalse()
        assertThat(packs.getPackByWhatsAppIdBlocking(pack.id)).isNull()
    }

    @Test
    fun uuidV7Packs_areLeftAlone_andASecondRunDoesNothing() = runTest(dispatcher) {
        val pack = packs.createPack("Baru", "Ana")
        (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success)
        insertLegacyPack()

        assertThat(migration().run()).isEqualTo(1)
        assertThat(migration().run()).isEqualTo(0)

        val current = db.packDao().get(pack.id)!!
        assertThat(current.whatsappIdentifier).isNull()
        assertThat(packs.getPackByWhatsAppIdBlocking(pack.id)!!.pack.id).isEqualTo(pack.id)
        assertThat(db.packDao().getAll()).hasSize(2)
    }

    @Test
    fun packWithOnlyALegacyLayerId_isMigratedToo() = runTest(dispatcher) {
        val pack = packs.createPack("Baru", "Ana")
        val stickerId = (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success).sticker.id
        val entity = db.stickerDao().getForPack(pack.id).single()
        val text = Layer.Text(
            id = "layer-1", text = "Halo", fontId = "inter", sizeSp = 40f, colorArgb = -1, bold = false,
            allCaps = false, align = com.ikanasinn.stikerin.core.model.TextAlign.CENTER, letterSpacingEm = 0f,
            lineHeight = 1f, curveDeg = 0f, outline = null, shadow = null, background = null,
            x = 256f, y = 256f, scale = 1f, rotationDeg = 0f,
        )
        db.stickerDao().upsert(entity.copy(layersJson = kotlinx.serialization.json.Json.encodeToString<List<Layer>>(listOf(text))))

        assertThat(migration().run()).isEqualTo(1)

        val migrated = db.packDao().getAll().single()
        assertThat(migrated.id).isNotEqualTo(pack.id)
        assertThat(migrated.whatsappIdentifier).isEqualTo(pack.id)
        val sticker = packs.getPackByWhatsAppIdBlocking(pack.id)!!.stickers.single()
        assertThat(sticker.id).isNotEqualTo(stickerId)
        assertThat(Ids.isUuidV7(sticker.layers.single().id)).isTrue()
        assertThat((sticker.layers.single() as Layer.Text).text).isEqualTo("Halo")
    }

    @Test
    fun finished_becomesTrueWhenTheRunEnds() = runTest(dispatcher) {
        val migration = migration()
        assertThat(migration.finished.value).isFalse()

        migration.run()

        assertThat(migration.finished.value).isTrue()
    }

    @Test
    fun aBrokenLegacyPack_doesNotStopTheOthers() = runTest(dispatcher) {
        // Inserted first, so it comes first: its source file is missing and it cannot be copied.
        db.packDao().insert(
            PackEntity(
                id = BROKEN_PACK, name = "Rusak", author = "Ana", isAnimated = false, trayIconPath = null,
                version = 1, createdAt = 1, updatedAt = 1,
            ),
        )
        db.stickerDao().insert(
            Sticker(
                id = "7b6a5c4d-3e2f-4a1b-9c8d-7e6f5a4b3c2d", packId = BROKEN_PACK, order = 0,
                source = StickerSource.Image("/missing/src.png"), maskPath = null, keepBackground = true,
                layers = emptyList(), emojis = listOf("😀"), effect = null, renderedPath = null,
            ).toEntity(createdAt = 1),
        )
        insertLegacyPack()
        val migration = migration()

        assertThat(migration.run()).isEqualTo(1)

        assertThat(migration.finished.value).isTrue()
        val ids = db.packDao().getAll().map { it.id }
        assertThat(ids).contains(BROKEN_PACK)
        assertThat(ids).doesNotContain(LEGACY_PACK)
        assertThat(packs.getPackByWhatsAppIdBlocking(LEGACY_PACK)).isNotNull()
    }

    @Test
    fun leftoverDirectoriesOfDeletedPacks_areRemoved() = runTest(dispatcher) {
        val pack = packs.createPack("Baru", "Ana")
        (stickers.addStaticSticker(pack.id, bitmap(), listOf("😀")) as AddStickerResult.Success)
        val orphan = fileStore.packDir(Ids.newId()).apply { mkdirs() }
        File(orphan, "src_x.png").writeBytes(ByteArray(4))

        migration().run()

        assertThat(orphan.exists()).isFalse()
        assertThat(fileStore.packDir(pack.id).exists()).isTrue()
    }

    private suspend fun insertLegacyPack() {
        val dir = fileStore.packDir(LEGACY_PACK).apply { mkdirs() }
        val source = File(dir, "src_$LEGACY_STICKER.png").apply { writeBytes(ByteArray(10) { 1 }) }
        val webp = File(dir, "$LEGACY_STICKER.webp").apply { writeBytes(WEBP) }
        val layerFile = fileStore.layerImageFile(LEGACY_PACK, LEGACY_STICKER, LEGACY_LAYER).apply { writeBytes(ByteArray(10) { 2 }) }
        val tray = File(dir, "tray.png").apply { writeBytes(ByteArray(10) { 3 }) }
        db.packDao().insert(
            PackEntity(
                id = LEGACY_PACK, name = "Kucing", author = "Ana", isAnimated = false, trayIconPath = tray.path,
                version = 3, createdAt = 1, updatedAt = 2, trayStickerId = LEGACY_STICKER,
            ),
        )
        val sticker = Sticker(
            id = LEGACY_STICKER,
            packId = LEGACY_PACK,
            order = 0,
            source = StickerSource.Image(source.path),
            maskPath = null,
            keepBackground = true,
            layers = listOf(
                Layer.Image(
                    id = LEGACY_LAYER, path = layerFile.path, maskPath = null, opacity = 1f,
                    x = 256f, y = 256f, scale = 1f, rotationDeg = 0f,
                ),
            ),
            emojis = listOf("😀"),
            effect = null,
            renderedPath = webp.path,
        )
        db.stickerDao().insert(sticker.toEntity(createdAt = 1))
    }

    private companion object {
        const val LEGACY_PACK = "3f2b8c1e-4d5a-4b6c-8d7e-9f0a1b2c3d4e"
        const val LEGACY_STICKER = "5a6b7c8d-9e0f-4a1b-8c2d-3e4f5a6b7c8d"
        const val LEGACY_LAYER = "9c8b7a6d-5e4f-4321-8abc-def012345678"
        const val BROKEN_PACK = "1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d"
        val WEBP = ByteArray(20) { 9 }
    }
}
