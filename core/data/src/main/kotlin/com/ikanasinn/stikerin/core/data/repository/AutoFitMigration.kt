package com.ikanasinn.stikerin.core.data.repository

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.FitResult
import com.ikanasinn.stikerin.core.webp.StaticStickerEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stickers made before the "Rapatkan" (auto fit) option were rendered without it, and the
 * database upgrade turned it on for all of them. This renders every static sticker again, once,
 * so the ones with empty space around the subject are zoomed to their content like new ones.
 *
 * A sticker whose render does not change is left alone. A pack with a changed sticker gets a new
 * version, so WhatsApp loads it again. Does nothing once it has run to the end.
 */
@Singleton
class AutoFitMigration @Inject constructor(
    private val packDao: PackDao,
    private val stickerDao: StickerDao,
    private val fileStore: FileStore,
    private val renderer: StickerRenderer,
    private val encoder: StaticStickerEncoder,
    private val trayIconMaker: TrayIconMaker,
    private val transactions: TransactionRunner,
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    /**
     * Returns how many stickers got a new render. A sticker that cannot be rendered (missing
     * source file, or too large to encode) keeps its old render; it does not stop the others.
     */
    suspend fun run(): Int = withContext(io) {
        if (dataStore.data.first()[DONE] == true) return@withContext 0
        var updated = 0
        for (pack in packDao.getAll()) {
            if (pack.isAnimated) continue
            for (sticker in stickerDao.getForPack(pack.id)) {
                try {
                    if (refit(pack, sticker)) updated++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Sticker ${sticker.id} keeps its old render", e)
                } catch (e: OutOfMemoryError) {
                    Log.w(TAG, "Sticker ${sticker.id} keeps its old render", e)
                }
            }
        }
        dataStore.edit { it[DONE] = true }
        updated
    }

    private suspend fun refit(pack: PackEntity, entity: StickerEntity): Boolean {
        val sticker = entity.toModel()
        if (sticker.source !is StickerSource.Image || !sticker.autoFit) return false
        val source = StickerBitmaps.loadSource(fileStore, pack.id, entity.id) ?: return false
        val rendered = renderer.renderStickerDetailed(
            source = source,
            mask = StickerBitmaps.loadMask(sticker.maskPath),
            layers = sticker.layers,
            images = StickerBitmaps.loadLayerImages(sticker.layers),
            effect = sticker.effect,
            autoFit = true,
        )
        if (!rendered.zoomed) return false
        val webp = (encoder.encode(rendered.bitmap) as? FitResult.Success)?.bytes ?: return false
        val isTray = pack.trayStickerId == entity.id
        val trayPng = if (isTray) trayIconMaker.encode(rendered.bitmap) else null

        // New file names: the old files stay valid until the database points at the new ones.
        val revision = fileStore.newRevision()
        val webpFile = fileStore.stickerWebpFile(pack.id, entity.id, revision)
        val trayFile = trayPng?.let { fileStore.trayFile(pack.id, revision) }
        var committed = false
        var oldTray: String? = null
        try {
            withContext(NonCancellable) {
                fileStore.writeAtomically(webpFile, webp)
                trayFile?.let { fileStore.writeAtomically(it, trayPng) }
                transactions.run {
                    // Edited meanwhile: that save already rendered it with the option.
                    val current = stickerDao.get(entity.id) ?: return@run
                    if (current.renderedPath != entity.renderedPath) return@run
                    oldTray = packDao.get(pack.id)?.trayIconPath
                    if (stickerDao.updateRenderedPath(entity.id, webpFile.path) == 0) return@run
                    if (trayFile != null) packDao.updateTrayPath(pack.id, trayFile.path, entity.id)
                    packDao.bumpVersion(pack.id, clock.now())
                    committed = true
                }
            }
        } finally {
            if (committed) {
                fileStore.deleteInPack(pack.id, entity.renderedPath)
                if (trayFile != null) fileStore.deleteInPack(pack.id, oldTray)
            } else {
                webpFile.delete()
                trayFile?.delete()
            }
        }
        return committed
    }

    private companion object {
        const val TAG = "AutoFitMigration"
        val DONE = booleanPreferencesKey("auto_fit_migrated")
    }
}
