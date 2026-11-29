package com.ikanasinn.stikerin.core.whatsapp

import android.content.ContentResolver
import android.net.Uri
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.testing.FakePackRepository
import com.ikanasinn.stikerin.core.testing.testPack
import com.ikanasinn.stikerin.core.testing.testSticker
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppContract as C

@RunWith(RobolectricTestRunner::class)
class StickerContentProviderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var provider: StickerContentProvider
    private lateinit var authority: String
    private lateinit var webp: File
    private lateinit var repo: FakePackRepository

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        authority = context.packageName + C.AUTHORITY_SUFFIX
        val dir = temp.newFolder("p1")
        val tray = File(dir, "tray.png").apply { writeBytes(ByteArray(10)) }
        webp = File(dir, "s0.webp").apply { writeBytes(ByteArray(1234)) }
        val stickers = listOf(
            testSticker("s0", emojis = listOf("😀", "😂")).copy(renderedPath = webp.path),
            testSticker("s1").copy(renderedPath = File(dir, "s1.webp").path),
        )
        repo = FakePackRepository(
            listOf(PackWithStickers(testPack("p1", version = 7).copy(trayIconPath = tray.path), stickers)),
        )
        provider = Robolectric.buildContentProvider(StickerContentProvider::class.java).get()
        provider.repositoryOverride = repo
        provider.attachInfo(context, android.content.pm.ProviderInfo().apply { this.authority = this@StickerContentProviderTest.authority })
    }

    private fun uri(vararg path: String): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_CONTENT).authority(authority).apply { path.forEach { appendPath(it) } }.build()

    @Test
    fun metadata_listsPackWithContractColumns() {
        provider.query(uri(C.METADATA), null, null, null, null).use { c ->
            assertThat(c.count).isEqualTo(1)
            c.moveToFirst()
            assertThat(c.getString(c.getColumnIndexOrThrow(C.STICKER_PACK_IDENTIFIER_IN_QUERY))).isEqualTo("p1")
            assertThat(c.getString(c.getColumnIndexOrThrow(C.STICKER_PACK_NAME_IN_QUERY))).isEqualTo("Kucing Kos")
            assertThat(c.getString(c.getColumnIndexOrThrow(C.STICKER_PACK_PUBLISHER_IN_QUERY))).isEqualTo("Saya")
            assertThat(c.getString(c.getColumnIndexOrThrow(C.STICKER_PACK_ICON_IN_QUERY))).isEqualTo("tray.png")
            assertThat(c.getString(c.getColumnIndexOrThrow(C.IMAGE_DATA_VERSION))).isEqualTo("7")
            assertThat(c.getInt(c.getColumnIndexOrThrow(C.AVOID_CACHE))).isEqualTo(0)
            assertThat(c.getInt(c.getColumnIndexOrThrow(C.ANIMATED_STICKER_PACK))).isEqualTo(0)
        }
        provider.query(uri(C.METADATA, "p1"), null, null, null, null).use { assertThat(it.count).isEqualTo(1) }
        provider.query(uri(C.METADATA, "nope"), null, null, null, null).use { assertThat(it.count).isEqualTo(0) }
    }

    @Test
    fun stickers_listFileNamesAndCommaSeparatedEmojis() {
        provider.query(uri(C.STICKERS, "p1"), null, null, null, null).use { c ->
            assertThat(c.count).isEqualTo(2)
            c.moveToFirst()
            assertThat(c.getString(c.getColumnIndexOrThrow(C.STICKER_FILE_NAME_IN_QUERY))).isEqualTo("s0.webp")
            assertThat(c.getString(c.getColumnIndexOrThrow(C.STICKER_FILE_EMOJI_IN_QUERY))).isEqualTo("😀,😂")
        }
    }

    @Test
    fun assets_openOnlyFilesOfThePack() {
        provider.openAssetFile(uri(C.STICKERS_ASSET, "p1", "s0.webp"), "r")!!.use { fd ->
            assertThat(fd.length).isEqualTo(1234)
        }
        assertThat(provider.openAssetFile(uri(C.STICKERS_ASSET, "p1", "tray.png"), "r")).isNotNull()
        // Listed but missing on disk, unknown file, unknown pack.
        assertThat(provider.openAssetFile(uri(C.STICKERS_ASSET, "p1", "s1.webp"), "r")).isNull()
        assertThat(provider.openAssetFile(uri(C.STICKERS_ASSET, "p1", "other.webp"), "r")).isNull()
        assertThat(provider.openAssetFile(uri(C.STICKERS_ASSET, "p2", "s0.webp"), "r")).isNull()
    }

    @Test
    fun types_matchSample() {
        assertThat(provider.getType(uri(C.STICKERS_ASSET, "p1", "s0.webp"))).isEqualTo("image/webp")
        assertThat(provider.getType(uri(C.STICKERS_ASSET, "p1", "tray.png"))).isEqualTo("image/png")
        assertThat(provider.getType(uri(C.METADATA))).isEqualTo("vnd.android.cursor.dir/vnd.$authority.metadata")
        assertThat(provider.getType(uri(C.METADATA, "p1"))).isEqualTo("vnd.android.cursor.item/vnd.$authority.metadata")
    }

    @Test
    fun revisionedTray_isListedAndServedUnderItsOwnName() {
        val tray = File(File(webp.parentFile, "tray_abc123.png").path).apply { writeBytes(ByteArray(10)) }
        repo.edit("p1") { it.copy(pack = it.pack.copy(trayIconPath = tray.path)) }

        provider.query(uri(C.METADATA, "p1"), null, null, null, null).use { c ->
            c.moveToFirst()
            assertThat(c.getString(c.getColumnIndexOrThrow(C.STICKER_PACK_ICON_IN_QUERY))).isEqualTo("tray_abc123.png")
        }
        assertThat(provider.openAssetFile(uri(C.STICKERS_ASSET, "p1", "tray_abc123.png"), "r")).isNotNull()
        // The old name no longer belongs to the pack.
        assertThat(provider.openAssetFile(uri(C.STICKERS_ASSET, "p1", "tray.png"), "r")).isNull()
    }
}
