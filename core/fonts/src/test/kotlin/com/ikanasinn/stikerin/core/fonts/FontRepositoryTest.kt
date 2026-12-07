package com.ikanasinn.stikerin.core.fonts

import android.content.Context
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FontRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fontBytes: ByteArray = checkNotNull(javaClass.classLoader!!.getResourceAsStream("test_font.ttf")).readBytes()

    private class FakeProvider(var supported: Boolean = true, var bytes: ByteArray? = null) : GoogleFontsProvider {
        val fetched = mutableListOf<String>()
        override val isSupported: Boolean get() = supported
        override suspend fun fetch(family: String): ByteArray? {
            fetched += family
            return bytes
        }
    }

    private val provider = FakeProvider()
    private val root by lazy { tmp.newFolder("fonts") }

    private fun repository() = LocalFontRepository(context, root, provider, Dispatchers.Unconfined)

    @Test
    fun catalog_hasUniqueIds_andBundledFontInEveryBuiltInCategory() {
        val fonts = repository().fonts.value
        assertThat(fonts.map { it.id }).containsNoDuplicates()
        FontCategory.entries.filter { it != FontCategory.Mine }.forEach { category ->
            assertThat(fonts.any { it.category == category && it.origin == FontOrigin.Bundled }).isTrue()
        }
        assertThat(fonts.filter { it.origin == FontOrigin.Google }.none { it.available }).isTrue()
        // Bundled families are not offered again for download.
        val bundledNames = fonts.filter { it.origin == FontOrigin.Bundled }.map { it.name }.toSet()
        assertThat(fonts.filter { it.origin == FontOrigin.Google }.map { it.name }.intersect(bundledNames)).isEmpty()
    }

    @Test
    fun bundledFonts_resolve() {
        val repo = repository()
        FontCatalog.bundled.forEach { font -> assertThat(repo.resolve(font.id)).isNotNull() }
        assertThat(repo.resolve("bundled:anton")).isNotSameInstanceAs(repo.resolve(FontIds.DEFAULT))
    }

    @Test
    fun unknownFont_resolvesToDefault() {
        val repo = repository()
        assertThat(repo.resolve("user:missing")).isSameInstanceAs(repo.resolve(FontIds.DEFAULT))
    }

    @Test
    fun withoutPlayServices_googleCatalogIsHidden() {
        provider.supported = false
        val repo = repository()
        assertThat(repo.downloadsSupported).isFalse()
        assertThat(repo.fonts.value.none { it.origin == FontOrigin.Google }).isTrue()
    }

    @Test
    fun download_storesFont_andSurvivesRestart() = runTest {
        provider.bytes = fontBytes
        val repo = repository()
        val id = FontIds.google("Oswald")
        assertThat(repo.download(id)).isTrue()
        assertThat(provider.fetched).containsExactly("Oswald")
        assertThat(repo.fonts.value.first { it.id == id }.available).isTrue()
        assertThat(repo.resolve(id)).isNotSameInstanceAs(repo.resolve(FontIds.DEFAULT))

        // Already there: no second fetch, and a fresh instance (app restart) still has it offline.
        assertThat(repo.download(id)).isTrue()
        assertThat(provider.fetched).hasSize(1)
        provider.supported = false
        val restarted = repository()
        assertThat(restarted.fonts.value.first { it.id == id }.available).isTrue()
    }

    @Test
    fun download_failure_returnsFalse() = runTest {
        provider.bytes = null
        val repo = repository()
        assertThat(repo.download(FontIds.google("Oswald"))).isFalse()
        provider.bytes = "not a font at all".toByteArray()
        assertThat(repo.download(FontIds.google("Oswald"))).isFalse()
        assertThat(repo.download(FontIds.google("Not In Catalog"))).isFalse()
        assertThat(root.listFiles()!!.filter { it.name.startsWith("gf_") }).isEmpty()
    }

    @Test
    fun import_validFont_appearsUnderMine() = runTest {
        val repo = repository()
        val result = repo.importBytes("Kartun Keren.ttf", fontBytes)
        assertThat(result).isInstanceOf(ImportFontResult.Success::class.java)
        val font = (result as ImportFontResult.Success).font
        assertThat(font.name).isEqualTo("Kartun Keren")
        assertThat(font.category).isEqualTo(FontCategory.Mine)
        assertThat(repo.fonts.value).contains(font)
        assertThat(repository().fonts.value).contains(font)
        val typeface: Typeface = repo.resolve(font.id)
        assertThat(typeface).isNotSameInstanceAs(repo.resolve(FontIds.DEFAULT))
    }

    @Test
    fun importedFont_isExportedAndRestoredUnderTheSameId() = runTest {
        val source = repository()
        val font = (source.importBytes("Kartun Keren.ttf", fontBytes) as ImportFontResult.Success).font
        val exported = source.importedFont(font.id)!!
        assertThat(exported.name).isEqualTo("Kartun Keren")
        assertThat(exported.file.readBytes()).isEqualTo(fontBytes)
        assertThat(source.importedFont(FontIds.DEFAULT)).isNull()

        root.deleteRecursively()
        val restored = repository()
        assertThat(restored.restoreImported(font.id, exported.name, fontBytes)).isTrue()

        assertThat(restored.fonts.value.map { it.id }).contains(font.id)
        assertThat(restored.resolve(font.id)).isNotSameInstanceAs(restored.resolve(FontIds.DEFAULT))
    }

    @Test
    fun restoreImported_rejectsBadIdsAndBytes() = runTest {
        val repo = repository()
        assertThat(repo.restoreImported("user:../x", "x", fontBytes)).isFalse()
        assertThat(repo.restoreImported(FontIds.google("Oswald"), "x", fontBytes)).isFalse()
        assertThat(repo.restoreImported(FontIds.imported("abc"), "x", ByteArray(100) { 7 })).isFalse()
    }

    @Test
    fun import_invalidBytes_isRejected_andLeavesNoFile() = runTest {
        val repo = repository()
        assertThat(repo.importBytes("evil.ttf", ByteArray(100) { 7 })).isEqualTo(ImportFontResult.Invalid)
        assertThat(root.listFiles()!!.filter { it.name.startsWith("user_") }).isEmpty()
        assertThat(repo.fonts.value.none { it.category == FontCategory.Mine }).isTrue()
    }

    @Test
    fun import_overSizeLimit_isRejected_andLeavesNoFile() = runTest {
        // A real font header followed by padding, one byte over the limit.
        val big = tmp.newFile("big.ttf").apply {
            outputStream().use { out ->
                out.write(fontBytes)
                out.write(ByteArray(FontFiles.MAX_BYTES + 1 - fontBytes.size))
            }
        }
        val repo = repository()

        assertThat(repo.import(android.net.Uri.fromFile(big))).isEqualTo(ImportFontResult.Invalid)

        assertThat(root.listFiles()!!.filter { it.name.startsWith("user_") }).isEmpty()
        assertThat(repo.fonts.value.none { it.category == FontCategory.Mine }).isTrue()
    }

    @Test
    fun import_storageFailure_isFailed_notInvalid() = runTest {
        // The font folder cannot be created because a file is in the way.
        val blocked = tmp.newFile("blocked")
        val repo = LocalFontRepository(context, blocked, provider, Dispatchers.Unconfined)

        assertThat(repo.importBytes("ok.ttf", fontBytes)).isEqualTo(ImportFontResult.Failed)
    }

    @Test
    fun fontFiles_helpers() {
        assertThat(FontFiles.looksLikeFont(fontBytes)).isTrue()
        assertThat(FontFiles.extension("OTTO1234567890".toByteArray())).isEqualTo("otf")
        assertThat(FontFiles.displayName(null, "Font")).isEqualTo("Font")
        assertThat(FontFiles.displayName("dir/My.Font.otf", "Font")).isEqualTo("My.Font")
    }
}
