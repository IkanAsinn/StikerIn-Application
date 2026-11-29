package com.ikanasinn.stikerin.core.whatsapp

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppContract as C
import javax.inject.Inject

/** What to do when the user taps "Tambahkan ke WhatsApp". */
sealed interface AddToWhatsAppAction {
    data object NotInstalled : AddToWhatsAppAction
    data object AlreadyAdded : AddToWhatsAppAction
    data class Launch(val intent: Intent) : AddToWhatsAppAction
}

/** Access to WhatsApp, behind an interface so ViewModels can be tested with a fake. */
interface WhatsAppGateway {
    fun isAnyWhatsAppInstalled(): Boolean

    /** True when every installed WhatsApp app already has the pack. Call off the main thread. */
    fun isPackAdded(packId: String): Boolean

    /** Decides how to add a pack. Call off the main thread (queries WhatsApp's provider). */
    fun prepareAdd(packId: String, packName: String): AddToWhatsAppAction

    /** Tells observers (WhatsApp) that pack metadata changed. */
    fun notifyPackChanged(packId: String)
}

/** Mirrors AddStickerPackActivity and WhitelistCheck from the official sample. */
class WhatsAppExporter @Inject constructor(
    @ApplicationContext private val context: Context,
) : WhatsAppGateway {
    val authority: String = context.packageName + C.AUTHORITY_SUFFIX

    override fun isAnyWhatsAppInstalled(): Boolean =
        isInstalled(C.CONSUMER_PACKAGE) || isInstalled(C.BUSINESS_PACKAGE)

    override fun isPackAdded(packId: String): Boolean = runCatching {
        if (!isAnyWhatsAppInstalled()) return false
        isWhitelistedIn(C.CONSUMER_PACKAGE, packId) && isWhitelistedIn(C.BUSINESS_PACKAGE, packId)
    }.getOrDefault(false)

    override fun prepareAdd(packId: String, packName: String): AddToWhatsAppAction {
        if (!isAnyWhatsAppInstalled()) return AddToWhatsAppAction.NotInstalled
        val inConsumer = runCatching { isWhitelistedIn(C.CONSUMER_PACKAGE, packId) }.getOrDefault(false)
        val inBusiness = runCatching { isWhitelistedIn(C.BUSINESS_PACKAGE, packId) }.getOrDefault(false)
        val base = Intent(C.ACTION_ENABLE_STICKER_PACK).apply {
            putExtra(C.EXTRA_STICKER_PACK_ID, packId)
            putExtra(C.EXTRA_STICKER_PACK_AUTHORITY, authority)
            putExtra(C.EXTRA_STICKER_PACK_NAME, packName)
        }
        return when {
            !inConsumer && !inBusiness -> AddToWhatsAppAction.Launch(Intent.createChooser(base, packName))
            !inConsumer -> AddToWhatsAppAction.Launch(base.setPackage(C.CONSUMER_PACKAGE))
            !inBusiness -> AddToWhatsAppAction.Launch(base.setPackage(C.BUSINESS_PACKAGE))
            else -> AddToWhatsAppAction.AlreadyAdded
        }
    }

    override fun notifyPackChanged(packId: String) {
        val resolver = context.contentResolver
        resolver.notifyChange(metadataUri(), null)
        resolver.notifyChange(metadataUri().buildUpon().appendPath(packId).build(), null)
    }

    private fun metadataUri(): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_CONTENT)
        .authority(authority)
        .appendPath(C.METADATA)
        .build()

    private fun isInstalled(packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** A WhatsApp app that is not installed counts as "added" (same as the sample). */
    private fun isWhitelistedIn(packageName: String, packId: String): Boolean {
        if (!isInstalled(packageName)) return true
        val providerAuthority = packageName + C.WHITELIST_PROVIDER_SUFFIX
        context.packageManager.resolveContentProvider(providerAuthority, PackageManager.GET_META_DATA)
            ?: return false
        val uri = Uri.Builder()
            .scheme(ContentResolver.SCHEME_CONTENT)
            .authority(providerAuthority)
            .appendPath(C.WHITELIST_QUERY_PATH)
            .appendQueryParameter(C.WHITELIST_AUTHORITY_PARAM, authority)
            .appendQueryParameter(C.WHITELIST_IDENTIFIER_PARAM, packId)
            .build()
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getInt(cursor.getColumnIndexOrThrow(C.WHITELIST_RESULT_COLUMN)) == 1
            }
        }
        return false
    }
}
