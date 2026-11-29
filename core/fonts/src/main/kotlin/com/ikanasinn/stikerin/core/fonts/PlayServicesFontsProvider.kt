package com.ikanasinn.stikerin.core.fonts

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.provider.FontRequest
import androidx.core.provider.FontsContractCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Google Fonts through the Downloadable Fonts provider of Google Play services. */
class PlayServicesFontsProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : GoogleFontsProvider {
    override val isSupported: Boolean
        get() = context.packageManager.resolveContentProvider(AUTHORITY, 0) != null

    override suspend fun fetch(family: String): ByteArray? = withContext(Dispatchers.IO) {
        val request = FontRequest(AUTHORITY, PACKAGE, "name=$family", R.array.com_google_android_gms_fonts_certs)
        val result = try {
            FontsContractCompat.fetchFonts(context, null, request)
        } catch (e: PackageManager.NameNotFoundException) {
            return@withContext null
        }
        if (result.statusCode != FontsContractCompat.FontFamilyResult.STATUS_OK) return@withContext null
        val font = result.fonts.firstOrNull { it.resultCode == FontsContractCompat.Columns.RESULT_CODE_OK }
            ?: return@withContext null
        context.contentResolver.openInputStream(font.uri)?.use { it.readBytes() }
    }

    private companion object {
        const val AUTHORITY = "com.google.android.gms.fonts"
        const val PACKAGE = "com.google.android.gms"
    }
}
