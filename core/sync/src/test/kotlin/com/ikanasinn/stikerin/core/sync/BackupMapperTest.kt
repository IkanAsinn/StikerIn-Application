package com.ikanasinn.stikerin.core.sync

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.BackupSticker
import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.QualityEffect
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.sync.api.PackDto
import com.ikanasinn.stikerin.core.sync.engine.BackupMapper
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class BackupMapperTest {
    private val ids = mapOf(
        "/p/anim.gif" to "f-src",
        "/p/img.png" to "f-img",
        "/p/imgmask.png" to "f-imgmask",
        "/p/tray.png" to "f-tray",
    )

    @Test
    fun animatedSticker_keepsTrimFpsAndCropThroughTheServer() {
        val pack = pack(
            BackupSticker(
                id = "s1",
                emojis = listOf("😹"),
                keepBackground = true,
                source = StickerSource.Gif("/p/anim.gif", 100, 2_100, fps = 10, crop = CropState(1.5f, 0.1f, -0.2f)),
                maskPath = null,
                layers = listOf(imageLayer()),
                effect = QualityEffect(48, 20, 1.5f, 0.2f, keepTextSharp = true),
            ),
            animated = true,
        )

        val dto = BackupMapper.toSaveDto(pack, baseVersion = 3, fileId = ids::get, font = { null })
        val sticker = dto.stickers.single()

        assertThat(dto.baseVersion).isEqualTo(3)
        assertThat(dto.trayFileId).isEqualTo("f-tray")
        assertThat(sticker.sourceKind).isEqualTo("gif")
        assertThat(sticker.trimStartMs).isEqualTo(100)
        assertThat(sticker.trimEndMs).isEqualTo(2_100)
        assertThat(sticker.sourceOptions!!["fps"]!!.jsonPrimitive.content).isEqualTo("10")
        val layer = sticker.layers.single().jsonObject
        assertThat(layer["fileId"]!!.jsonPrimitive.content).isEqualTo("f-img")
        assertThat(layer["maskFileId"]!!.jsonPrimitive.content).isEqualTo("f-imgmask")
        assertThat(layer.containsKey("path")).isFalse()
        assertThat(layer.containsKey("maskPath")).isFalse()

        val server = PackDto(dto.id, dto.name, dto.author, dto.isAnimated, dto.trayFileId, 4, null, dto.stickers)
        val downloaded = BackupMapper.fileIds(server).associateWith { "/download/$it" }
        val restored = BackupMapper.toBackupPack(server, downloaded)!!.stickers.single()

        val source = restored.source as StickerSource.Gif
        assertThat(source.path).isEqualTo("/download/f-src")
        assertThat(source.fps).isEqualTo(10)
        assertThat(source.crop).isEqualTo(CropState(1.5f, 0.1f, -0.2f))
        assertThat(source.trimEndMs).isEqualTo(2_100)
        assertThat(restored.effect).isEqualTo(pack.stickers.single().effect)
        val image = restored.layers.single() as Layer.Image
        assertThat(image.path).isEqualTo("/download/f-img")
        assertThat(image.maskPath).isEqualTo("/download/f-imgmask")
        assertThat(image.opacity).isEqualTo(0.8f)
    }

    @Test
    fun staticSticker_withAutoFitOn_hasNoSourceOptions_andRestoresOn() {
        val pack = pack(sticker("s1", "/p/img.png"))

        val dto = BackupMapper.toSaveDto(pack, baseVersion = null, fileId = ids::get, font = { null })

        assertThat(dto.stickers.single().sourceOptions).isNull()
        val restored = restore(dto.stickers).single()
        assertThat(restored.autoFit).isTrue()
    }

    @Test
    fun staticSticker_withAutoFitOff_keepsItThroughTheServer() {
        val pack = pack(sticker("s1", "/p/img.png").copy(autoFit = false))

        val dto = BackupMapper.toSaveDto(pack, baseVersion = null, fileId = ids::get, font = { null })

        assertThat(dto.stickers.single().sourceOptions!!["autoFit"]!!.jsonPrimitive.content).isEqualTo("false")
        assertThat(restore(dto.stickers).single().autoFit).isFalse()
    }

    @Test
    fun animatedSticker_neverWritesAutoFit() {
        val animated = sticker("s1", "/p/anim.gif").copy(
            source = StickerSource.Gif("/p/anim.gif", 0, 1_000),
            autoFit = false,
        )

        val dto = BackupMapper.toSaveDto(pack(animated, animated = true), baseVersion = null, fileId = ids::get, font = { null })

        assertThat(dto.stickers.single().sourceOptions!!.containsKey("autoFit")).isFalse()
    }

    private fun restore(stickers: List<com.ikanasinn.stikerin.core.sync.api.StickerDto>): List<BackupSticker> {
        val server = PackDto("p1", "Kucing", "Ana", false, null, 1, null, stickers)
        val downloaded = BackupMapper.fileIds(server).associateWith { "/download/$it" }
        return BackupMapper.toBackupPack(server, downloaded)!!.stickers
    }

    @Test
    fun missingFiles_leaveOutTheStickerOrLayer() {
        val pack = pack(
            sticker("s1", "/p/missing.png", layers = emptyList()),
            sticker("s2", "/p/img.png", layers = listOf(imageLayer().copy(path = "/p/missing-layer.png"))),
        )

        val dto = BackupMapper.toSaveDto(pack, null, ids::get) { null }

        assertThat(dto.stickers.map { it.id }).containsExactly("s2")
        assertThat(dto.stickers.single().layers).isEmpty()
    }

    @Test
    fun serverPack_withMissingDownload_isNotRestored() {
        val dto = BackupMapper.toSaveDto(pack(sticker("s1", "/p/img.png")), null, ids::get) { null }
        val server = PackDto(dto.id, dto.name, dto.author, false, null, 1, null, dto.stickers)

        assertThat(BackupMapper.toBackupPack(server, emptyMap())).isNull()
    }

    @Test
    fun unknownLayerType_isLeftOut() {
        val dto = BackupMapper.toSaveDto(pack(sticker("s1", "/p/img.png")), null, ids::get) { null }
        val future = JsonObject(mapOf("type" to JsonPrimitive("sound"), "id" to JsonPrimitive("x")))
        val server = PackDto(dto.id, dto.name, dto.author, false, null, 1, null, dto.stickers.map { it.copy(layers = JsonArray(listOf(future))) })

        val restored = BackupMapper.toBackupPack(server, BackupMapper.fileIds(server).associateWith { "/d/$it" })!!

        assertThat(restored.stickers.single().layers).isEmpty()
    }

    private fun pack(vararg stickers: BackupSticker, animated: Boolean = false) =
        BackupPack("p1", "Kucing", "Ana", animated, "/p/tray.png", stickers.toList())

    private fun sticker(id: String, source: String, layers: List<Layer> = emptyList()) = BackupSticker(
        id = id, emojis = listOf("😀"), keepBackground = true, source = StickerSource.Image(source),
        maskPath = null, layers = layers, effect = null,
    )

    private fun imageLayer() = Layer.Image(
        id = "l1", path = "/p/img.png", maskPath = "/p/imgmask.png", opacity = 0.8f,
        x = 100f, y = 120f, scale = 0.5f, rotationDeg = 15f,
    )
}
