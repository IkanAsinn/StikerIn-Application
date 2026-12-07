package com.ikanasinn.stikerin.core.fonts

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.res.ResourcesCompat
import com.ikanasinn.stikerin.core.model.Ids
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** Maps a font id to a typeface. Unknown or missing fonts resolve to the default font. */
fun interface TypefaceResolver {
    fun resolve(fontId: String): Typeface
}

sealed interface ImportFontResult {
    data class Success(val font: FontInfo) : ImportFontResult

    /** Not a .ttf/.otf font, or too large. */
    data object Invalid : ImportFontResult
    data object Failed : ImportFontResult
}

interface FontRepository : TypefaceResolver {
    /** Bundled, Google (downloaded or not) and imported fonts, in catalog order. */
    val fonts: StateFlow<List<FontInfo>>

    /** False without Google Play services: the Google catalog is then left out of [fonts]. */
    val downloadsSupported: Boolean

    /** Downloads a Google font and keeps a copy, so stickers render offline later. */
    suspend fun download(fontId: String): Boolean

    /** Copies a .ttf/.otf into app storage; it appears under [FontCategory.Mine]. */
    suspend fun import(uri: Uri): ImportFontResult

    /** An imported font's name and file, for the backup; null for other fonts and unknown ids. */
    fun importedFont(fontId: String): ImportedFont?

    /**
     * Restores an imported font from the backup under its original [fontId], so stickers that use
     * it render with it. Returns false when [bytes] are not a usable font.
     */
    suspend fun restoreImported(fontId: String, name: String, bytes: ByteArray): Boolean
}

/** An imported font file (see [FontRepository.importedFont]). */
class ImportedFont(val name: String, val file: File)

/** Fetches Google Fonts files (the real one goes through Google Play services). */
interface GoogleFontsProvider {
    val isSupported: Boolean
    suspend fun fetch(family: String): ByteArray?
}

@Serializable
internal data class StoredFont(
    val id: String,
    val name: String,
    val category: FontCategory,
    val origin: FontOrigin,
    val file: String,
)

/**
 * Fonts on this device. Downloaded and imported font files live in [rootDir] (`filesDir/fonts/`)
 * with a small `index.json`, so no database table is needed.
 */
class LocalFontRepository(
    private val context: Context,
    private val rootDir: File,
    private val provider: GoogleFontsProvider,
    private val io: CoroutineDispatcher,
) : FontRepository {
    private val indexFile = File(rootDir, INDEX_FILE)
    private val mutex = Mutex()
    private val typefaces = ConcurrentHashMap<String, Typeface>()
    /** Written under [mutex]; read from any thread by [resolve]. */
    @Volatile
    private var stored: List<StoredFont> = readIndex()

    override val downloadsSupported: Boolean get() = provider.isSupported

    private val _fonts = MutableStateFlow(buildList())
    override val fonts: StateFlow<List<FontInfo>> = _fonts

    private val defaultTypeface: Typeface by lazy {
        FontCatalog.bundled.first { it.id == FontIds.DEFAULT }.let { load(it) } ?: Typeface.DEFAULT
    }

    override fun resolve(fontId: String): Typeface = typefaces[fontId] ?: run {
        val typeface = FontCatalog.bundled.firstOrNull { it.id == fontId }?.let { load(it) }
            ?: stored.firstOrNull { it.id == fontId }?.let { load(File(rootDir, it.file)) }
        // Only real fonts are cached: a Google font may still arrive later.
        typeface?.also { typefaces[fontId] = it } ?: defaultTypeface
    }

    override suspend fun download(fontId: String): Boolean = withContext(io) {
        val family = FontIds.googleFamily(fontId) ?: return@withContext false
        val font = FontCatalog.google.firstOrNull { it.family == family } ?: return@withContext false
        if (stored.any { it.id == fontId }) return@withContext true
        if (!provider.isSupported) return@withContext false
        val bytes = try {
            provider.fetch(family)
        } catch (e: IOException) {
            null
        } ?: return@withContext false
        if (!FontFiles.looksLikeFont(bytes)) return@withContext false
        val name = "gf_${family.lowercase().replace(Regex("[^a-z0-9]+"), "_")}.${FontFiles.extension(bytes)}"
        try {
            store(StoredFont(fontId, family, font.category, FontOrigin.Google, name), bytes) != null
        } catch (e: IOException) {
            false
        }
    }

    override suspend fun import(uri: Uri): ImportFontResult = withContext(io) {
        val resolver = context.contentResolver
        // The name is only cosmetic: an odd or revoked URI must not crash the import.
        val displayName = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: RuntimeException) {
            null
        }
        val bytes = try {
            resolver.openInputStream(uri)?.use { input ->
                readAtMost(input, FontFiles.MAX_BYTES) ?: return@withContext ImportFontResult.Invalid
            }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } ?: return@withContext ImportFontResult.Failed
        importBytes(displayName, bytes)
    }

    override fun importedFont(fontId: String): ImportedFont? {
        val entry = stored.firstOrNull { it.id == fontId && it.origin == FontOrigin.Imported } ?: return null
        val file = File(rootDir, entry.file)
        return if (file.isFile) ImportedFont(entry.name, file) else null
    }

    override suspend fun restoreImported(fontId: String, name: String, bytes: ByteArray): Boolean = withContext(io) {
        val key = FontIds.importedKey(fontId) ?: return@withContext false
        if (stored.any { it.id == fontId }) return@withContext true
        if (bytes.size > FontFiles.MAX_BYTES || !FontFiles.looksLikeFont(bytes)) return@withContext false
        val entry = StoredFont(
            id = fontId,
            name = name.trim().take(MAX_RESTORED_NAME).ifEmpty { DEFAULT_IMPORT_NAME },
            category = FontCategory.Mine,
            origin = FontOrigin.Imported,
            file = "user_$key.${FontFiles.extension(bytes)}",
        )
        try {
            store(entry, bytes) != null
        } catch (e: IOException) {
            false
        }
    }

    /** The part of [import] after reading the file; separate for tests. */
    internal suspend fun importBytes(fileName: String?, bytes: ByteArray): ImportFontResult = withContext(io) {
        if (bytes.size > FontFiles.MAX_BYTES || !FontFiles.looksLikeFont(bytes)) return@withContext ImportFontResult.Invalid
        val key = Ids.newShortKey()
        val entry = StoredFont(
            id = FontIds.imported(key),
            name = FontFiles.displayName(fileName, fallback = DEFAULT_IMPORT_NAME),
            category = FontCategory.Mine,
            origin = FontOrigin.Imported,
            file = "user_$key.${FontFiles.extension(bytes)}",
        )
        val info = try {
            store(entry, bytes)
        } catch (e: IOException) {
            return@withContext ImportFontResult.Failed
        }
        if (info == null) ImportFontResult.Invalid else ImportFontResult.Success(info)
    }

    /**
     * Writes the file, checks Android can load it, then records it in the index. Returns null when
     * the bytes are not a font Android can load; throws [IOException] when storage fails.
     */
    private suspend fun store(entry: StoredFont, bytes: ByteArray): FontInfo? = mutex.withLock {
        val file = File(rootDir, entry.file)
        try {
            rootDir.mkdirs()
            writeAtomically(file, bytes)
            val typeface = load(file)
            if (typeface == null) {
                file.delete()
                return null
            }
            val next = stored.filterNot { it.id == entry.id } + entry
            writeAtomically(indexFile, JSON.encodeToString(next).toByteArray())
            stored = next
            typefaces[entry.id] = typeface
            _fonts.value = buildList()
            entry.toInfo()
        } catch (e: IOException) {
            file.delete()
            throw e
        }
    }

    private fun buildList(): List<FontInfo> {
        val downloaded = stored.filter { it.origin == FontOrigin.Google }.associateBy { it.id }
        val bundled = FontCatalog.bundled.map { FontInfo(it.id, it.name, it.category, FontOrigin.Bundled, available = true) }
        val google = FontCatalog.google
            .filter { provider.isSupported || it.id in downloaded }
            .map { FontInfo(it.id, it.family, it.category, FontOrigin.Google, available = it.id in downloaded) }
        val imported = stored.filter { it.origin == FontOrigin.Imported }.map { it.toInfo() }
        return bundled + google + imported
    }

    private fun StoredFont.toInfo() = FontInfo(id, name, category, origin, available = true)

    private fun load(font: BundledFont): Typeface? = try {
        ResourcesCompat.getFont(context, font.resId)
    } catch (e: Exception) {
        null
    }

    private fun load(file: File): Typeface? {
        if (!file.isFile) return null
        return try {
            // Typeface.createFromFile falls back to the default font silently; Font.Builder throws.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Font.Builder(file).build()
            Typeface.createFromFile(file)
        } catch (e: Exception) {
            null
        }
    }

    /** The whole stream, or null when it is longer than [limit] bytes. */
    private fun readAtMost(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) return null
            out.write(buffer, 0, n)
        }
    }

    private fun readIndex(): List<StoredFont> = try {
        if (indexFile.isFile) JSON.decodeFromString<List<StoredFont>>(indexFile.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("Cannot write ${target.name}")
        }
    }

    private companion object {
        const val INDEX_FILE = "index.json"
        const val DEFAULT_IMPORT_NAME = "Font"
        const val MAX_RESTORED_NAME = 40
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
