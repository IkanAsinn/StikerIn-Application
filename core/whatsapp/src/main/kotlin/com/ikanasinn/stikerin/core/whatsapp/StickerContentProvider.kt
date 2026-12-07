package com.ikanasinn.stikerin.core.whatsapp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.repository.PackRepository
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppContract as C
import java.io.File

/**
 * Serves sticker packs to WhatsApp. Follows the contract of the official sample
 * (URI shapes, column names, MIME types). Packs are read live from Room, so unlike the
 * sample no URI needs to be registered per file.
 */
class StickerContentProvider : ContentProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ProviderEntryPoint {
        fun packRepository(): PackRepository
    }

    private lateinit var authority: String
    private val matcher = UriMatcher(UriMatcher.NO_MATCH)

    /** Set by tests; production code resolves the repository through Hilt. */
    @androidx.annotation.VisibleForTesting
    internal var repositoryOverride: PackRepository? = null

    private val repository: PackRepository by lazy {
        repositoryOverride ?: EntryPointAccessors.fromApplication(
            requireNotNull(context).applicationContext,
            ProviderEntryPoint::class.java,
        ).packRepository()
    }

    override fun onCreate(): Boolean {
        val ctx = requireNotNull(context)
        authority = ctx.packageName + C.AUTHORITY_SUFFIX
        matcher.addURI(authority, C.METADATA, METADATA_CODE)
        matcher.addURI(authority, "${C.METADATA}/*", METADATA_SINGLE_CODE)
        matcher.addURI(authority, "${C.STICKERS}/*", STICKERS_CODE)
        matcher.addURI(authority, "${C.STICKERS_ASSET}/*/*", ASSET_CODE)
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = when (matcher.match(uri)) {
        METADATA_CODE -> packCursor(uri, repository.getPacksBlocking())
        METADATA_SINGLE_CODE ->
            packCursor(uri, listOfNotNull(uri.lastPathSegment?.let(repository::getPackByWhatsAppIdBlocking)))
        STICKERS_CODE -> stickerCursor(uri, uri.lastPathSegment?.let(repository::getPackByWhatsAppIdBlocking))
        else -> throw IllegalArgumentException("Unknown URI: $uri")
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (matcher.match(uri) != ASSET_CODE) return null
        val segments = uri.pathSegments
        require(segments.size == 3) { "path segments should be 3, uri is: $uri" }
        val identifier = segments[1]
        val fileName = segments[2]
        val pack = repository.getPackByWhatsAppIdBlocking(identifier) ?: return null
        val file = resolveFile(pack, fileName) ?: return null
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, file.length())
    }

    /** Only files that belong to the pack can be opened. */
    private fun resolveFile(pack: PackWithStickers, fileName: String): File? {
        val tray = pack.pack.trayIconPath?.let(::File)
        if (tray != null && FileStore.isTrayFileName(fileName) && tray.name == fileName) {
            return tray.takeIf { it.isFile }
        }
        return pack.stickers
            .mapNotNull { it.renderedPath?.let(::File) }
            .firstOrNull { it.name == fileName }
            ?.takeIf { it.isFile }
    }

    override fun getType(uri: Uri): String = when (matcher.match(uri)) {
        METADATA_CODE -> "vnd.android.cursor.dir/vnd.$authority.${C.METADATA}"
        METADATA_SINGLE_CODE -> "vnd.android.cursor.item/vnd.$authority.${C.METADATA}"
        STICKERS_CODE -> "vnd.android.cursor.dir/vnd.$authority.${C.STICKERS}"
        ASSET_CODE -> if (uri.lastPathSegment.orEmpty().endsWith(".png")) "image/png" else "image/webp"
        else -> throw IllegalArgumentException("Unknown URI: $uri")
    }

    private fun packCursor(uri: Uri, packs: List<PackWithStickers>): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                C.STICKER_PACK_IDENTIFIER_IN_QUERY,
                C.STICKER_PACK_NAME_IN_QUERY,
                C.STICKER_PACK_PUBLISHER_IN_QUERY,
                C.STICKER_PACK_ICON_IN_QUERY,
                C.ANDROID_APP_DOWNLOAD_LINK_IN_QUERY,
                C.IOS_APP_DOWNLOAD_LINK_IN_QUERY,
                C.PUBLISHER_EMAIL,
                C.PUBLISHER_WEBSITE,
                C.PRIVACY_POLICY_WEBSITE,
                C.LICENSE_AGREEMENT_WEBSITE,
                C.IMAGE_DATA_VERSION,
                C.AVOID_CACHE,
                C.ANIMATED_STICKER_PACK,
            ),
        )
        packs.forEach { (pack, _) ->
            // The tray file name changes when the tray is regenerated (see FileStore).
            val trayName = pack.trayIconPath?.let { File(it).name } ?: FileStore.TRAY_FILE_NAME
            cursor.newRow()
                .add(pack.whatsAppId)
                .add(pack.name)
                .add(pack.author)
                .add(trayName)
                .add("")
                .add("")
                .add("")
                .add("")
                .add("")
                .add("")
                .add(pack.version.toString())
                .add(0)
                .add(if (pack.isAnimated) 1 else 0)
        }
        cursor.setNotificationUri(requireNotNull(context).contentResolver, uri)
        return cursor
    }

    private fun stickerCursor(uri: Uri, pack: PackWithStickers?): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                C.STICKER_FILE_NAME_IN_QUERY,
                C.STICKER_FILE_EMOJI_IN_QUERY,
                C.STICKER_FILE_ACCESSIBILITY_TEXT_IN_QUERY,
            ),
        )
        pack?.stickers?.forEach { sticker ->
            val fileName = sticker.renderedPath?.let { File(it).name } ?: return@forEach
            cursor.addRow(arrayOf<Any?>(fileName, sticker.emojis.joinToString(","), null))
        }
        cursor.setNotificationUri(requireNotNull(context).contentResolver, uri)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Not supported")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Not supported")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("Not supported")

    private companion object {
        const val METADATA_CODE = 1
        const val METADATA_SINGLE_CODE = 2
        const val STICKERS_CODE = 3
        const val ASSET_CODE = 4
    }
}
