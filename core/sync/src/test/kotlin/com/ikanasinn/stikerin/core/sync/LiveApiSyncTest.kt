package com.ikanasinn.stikerin.core.sync

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.sync.BackupPack
import com.ikanasinn.stikerin.core.data.sync.BackupSticker
import com.ikanasinn.stikerin.core.fonts.FontIds
import com.ikanasinn.stikerin.core.fonts.ImportedFont
import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.Ids
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.model.TextAlign
import com.ikanasinn.stikerin.core.sync.api.OkHttpStikerinApi
import com.ikanasinn.stikerin.core.sync.engine.SyncEngine
import com.ikanasinn.stikerin.core.testing.FakeFontRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Duration.Companion.minutes

/**
 * Two phones syncing through a real Stikerin API (with SeaweedFS). Skipped unless
 * STIKERIN_LIVE_API is set to the API's base URL and STIKERIN_LIVE_TOKEN_URL to a URL that
 * returns {"t":"<access token>"} for a test user (e.g. a local fake OIDC issuer).
 */
class LiveApiSyncTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val baseUrl: String? = System.getenv("STIKERIN_LIVE_API")
    private val tokenUrl: String? = System.getenv("STIKERIN_LIVE_TOKEN_URL")
    private val client = OkHttpClient()

    @Test
    fun twoPhones_backupRestoreEditAndConflict() = runTest(timeout = 2.minutes) {
        assumeTrue(baseUrl != null && tokenUrl != null)
        val token = client.newCall(Request.Builder().url(tokenUrl!!).build()).execute().use { response ->
            Regex("\"t\"\\s*:\\s*\"([^\"]+)\"").find(response.body.string())!!.groupValues[1]
        }
        val api = OkHttpStikerinApi(baseUrl!!, client, { token }, Dispatchers.IO)

        val phoneA = FakePackSyncStore(temp.newFolder("a"))
        val fontsA = FakeFontRepository()
        val fontId = FontIds.imported("live${Ids.newShortKey()}")
        fontsA.imported[fontId] = ImportedFont("Font Hidup", File(phoneA.file("font.ttf", ByteArray(300) { 7 })))
        val engineA = SyncEngine(phoneA, api, fontsA, FakeCursorStore(), temp.newFolder("sa")) { "$it (konflik)" }

        val phoneB = FakePackSyncStore(temp.newFolder("b"))
        val fontsB = FakeFontRepository()
        val engineB = SyncEngine(phoneB, api, fontsB, FakeCursorStore(), temp.newFolder("sb")) { "$it (konflik)" }

        // Phone A backs up a static pack with mask, image layer and text in an imported font,
        // and an animated pack.
        val staticId = Ids.newId()
        val animatedId = Ids.newId()
        phoneA.edit(
            BackupPack(
                id = staticId, name = "Live statis", author = "Ana", isAnimated = false,
                trayPath = phoneA.file("tray.png", bytes(1)),
                stickers = listOf(
                    BackupSticker(
                        id = Ids.newId(), emojis = listOf("😀"), keepBackground = false,
                        source = StickerSource.Image(phoneA.file("src.png", bytes(2))),
                        maskPath = phoneA.file("mask.png", bytes(3)),
                        layers = listOf(
                            Layer.Image(Ids.newId(), phoneA.file("img.png", bytes(4)), phoneA.file("imgmask.png", bytes(5)), 0.5f, 10f, 20f, 1f, 0f),
                            text(fontId),
                        ),
                        effect = null,
                    ),
                ),
            ),
        )
        phoneA.edit(
            BackupPack(
                id = animatedId, name = "Live animasi", author = "Ana", isAnimated = true, trayPath = null,
                stickers = listOf(
                    BackupSticker(
                        id = Ids.newId(), emojis = listOf("🔥"), keepBackground = true,
                        source = StickerSource.Video(phoneA.file("clip.video", bytes(6)), 500, 2_500, fps = 20, crop = CropState(2f, 0.1f, 0f)),
                        maskPath = null, layers = emptyList(), effect = null,
                    ),
                ),
            ),
        )
        assertThat(engineA.sync().uploaded).isEqualTo(2)

        // Phone B restores both with identical content.
        val restored = engineB.sync()
        assertThat(restored.downloaded).isAtLeast(2)
        val staticOnB = phoneB.readPack(staticId)!!.pack
        val sticker = staticOnB.stickers.single()
        assertThat(File((sticker.source as StickerSource.Image).path).readBytes()).isEqualTo(bytes(2))
        assertThat(File(sticker.maskPath!!).readBytes()).isEqualTo(bytes(3))
        val image = sticker.layers[0] as Layer.Image
        assertThat(File(image.path).readBytes()).isEqualTo(bytes(4))
        assertThat(File(image.maskPath!!).readBytes()).isEqualTo(bytes(5))
        assertThat((sticker.layers[1] as Layer.Text).fontId).isEqualTo(fontId)
        assertThat(fontsB.restored[fontId]).isEqualTo(ByteArray(300) { 7 })
        val video = phoneB.readPack(animatedId)!!.pack.stickers.single().source as StickerSource.Video
        assertThat(video.fps).isEqualTo(20)
        assertThat(video.crop).isEqualTo(CropState(2f, 0.1f, 0f))
        assertThat(video.trimStartMs).isEqualTo(500)

        // B renames; A edits too: A ends up with B's version plus a "(konflik)" copy.
        phoneB.edit(staticOnB.copy(name = "Dari B"))
        engineB.sync()
        phoneA.edit(phoneA.readPack(staticId)!!.pack.copy(author = "Diubah di A"))
        val conflict = engineA.sync()
        assertThat(conflict.conflicts).isEqualTo(1)
        assertThat(phoneA.readPack(staticId)!!.pack.name).isEqualTo("Dari B")
        assertThat(phoneA.packs.value.values.map { it.pack.name }).contains("Live statis (konflik)")

        // A deletes the animated pack; B follows.
        phoneA.deleteOnPhone(animatedId)
        engineA.sync()
        engineB.sync()
        assertThat(phoneB.readPack(animatedId)).isNull()
        // The conflict copy reached B too.
        assertThat(phoneB.packs.value.values.map { it.pack.name }).contains("Live statis (konflik)")
    }

    private fun bytes(seed: Int) = ByteArray(200 + seed) { (it * seed).toByte() }

    private fun text(fontId: String) = Layer.Text(
        id = Ids.newId(), text = "anjay", fontId = fontId, sizeSp = 40f, colorArgb = -1, bold = true, allCaps = false,
        align = TextAlign.CENTER, letterSpacingEm = 0f, lineHeight = 1.2f, curveDeg = 0f,
        outline = null, shadow = null, background = null, x = 256f, y = 256f, scale = 1f, rotationDeg = 0f,
    )
}
