package com.ikanasinn.stikerin.core.data.repository

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.ikanasinn.stikerin.core.data.di.IoDispatcher
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.database.TransactionRunner
import com.ikanasinn.stikerin.core.database.dao.PackDao
import com.ikanasinn.stikerin.core.database.dao.StickerDao
import com.ikanasinn.stikerin.core.database.entity.PackEntity
import com.ikanasinn.stikerin.core.database.entity.StickerEntity
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.Sticker
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.FitResult
import com.ikanasinn.stikerin.core.webp.StaticStickerEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stickers made before the "Rapatkan" (auto fit) option were rendered without it, and the
 * database upgrade turned it on for all of them. This renders every static sticker again, once,
 * so the ones with empty space around the subject are zoomed to their content like new ones.
 *
 * A sticker whose render does not change is left alone, so it is safe to run again after it was
 * interrupted. A pack with changed stickers gets one new version, so WhatsApp loads it again.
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
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    /**
     * Returns how many stickers got a new render. A sticker that cannot be rendered in full (a
     * missing file, or too large to encode) keeps its old render. After an unexpected failure,
     * such as a full disk, the next start tries again, up to [MAX_ATTEMPTS] times in all.
     */
    suspend fun run(): Int = withContext(io) {
        val preferences = dataStore.data.first()
        if (preferences[DONE] == true) return@withContext 0
        var updated = 0
        var failed = false
        for (pack in packDao.getAll()) {
            if (pack.isAnimated) continue
            val renders = stickerDao.getForPack(pack.id).mapNotNull { sticker ->
                attempt("Sticker ${sticker.id}", onFailure = { failed = true }) { render(pack, sticker) }
            }
            if (renders.isEmpty()) continue
            updated += attempt("Pack ${pack.id}", onFailure = { failed = true }) { save(pack.id, renders) } ?: 0
        }
        val attempts = (preferences[ATTEMPTS] ?: 0) + 1
        dataStore.edit {
            it[ATTEMPTS] = attempts
            if (!failed || attempts >= MAX_ATTEMPTS) it[DONE] = true
        }
        updated
    }

    private inline fun <T> attempt(what: String, onFailure: () -> Unit, block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$what keeps its old render", e)
        onFailure()
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "$what keeps its old render", e)
        onFailure()
        null
    }

    /** A new render that is not saved yet. [trayPng] is set when the sticker is the tray icon. */
    private class NewRender(val old: StickerEntity, val webp: ByteArray, val trayPng: ByteArray?)

    /** Null when the sticker should keep its current render. */
    private fun render(pack: PackEntity, entity: StickerEntity): NewRender? {
        val sticker = entity.toModel()
        if (sticker.source !is StickerSource.Image || !sticker.autoFit) return null
        // Rendering without a missing mask or layer would lose it from the sticker for good.
        if (!sticker.hasAllFiles()) return null
        val source = StickerBitmaps.loadSource(fileStore, pack.id, entity.id) ?: return null
        val rendered = renderer.renderStickerDetailed(
            source = source,
            mask = StickerBitmaps.loadMask(sticker.maskPath),
            layers = sticker.layers,
            images = StickerBitmaps.loadLayerImages(sticker.layers),
            effect = sticker.effect,
            autoFit = true,
        )
        if (!rendered.zoomed) return null
        val webp = (encoder.encode(rendered.bitmap) as? FitResult.Success)?.bytes ?: return null
        val current = entity.renderedPath?.let(::File)?.takeIf { it.isFile }?.readBytes()
        // Already zoomed: made after the update, or by an earlier run that was interrupted.
        if (current != null && current.contentEquals(webp)) return null
        val trayPng = if (pack.trayStickerId == entity.id) trayIconMaker.encode(rendered.bitmap) else null
        return NewRender(entity, webp, trayPng)
    }

    private fun Sticker.hasAllFiles(): Boolean {
        val layerFiles = layers.filterIsInstance<Layer.Image>().flatMap { listOf(it.path, it.maskPath) }
        return (layerFiles + maskPath).filterNotNull().all { File(it).isFile }
    }

    /** Points the pack at [renders] in one transaction and returns how many were used. */
    private suspend fun save(packId: String, renders: List<NewRender>): Int = withContext(NonCancellable) {
        // New file names: the old files stay valid until the database points at the new ones.
        val revision = fileStore.newRevision()
        val webpFiles = renders.associateWith { fileStore.stickerWebpFile(packId, it.old.id, revision) }
        val trayFile = fileStore.trayFile(packId, revision)
        // Until the commit succeeds, the new files are the ones nothing points to.
        var unreferenced: List<String?> = webpFiles.values.map { it.path } + trayFile.path
        try {
            webpFiles.forEach { (render, file) ->
                fileStore.writeAtomically(file, render.webp)
                render.trayPng?.let { fileStore.writeAtomically(trayFile, it) }
            }
            var used = 0
            val stale = transactions.run {
                val stale = mutableListOf<String?>()
                var trayUsed = false
                webpFiles.forEach { (render, file) ->
                    val id = render.old.id
                    // Deleted or edited meanwhile: an edit already rendered it with the option.
                    if (stickerDao.get(id)?.renderedPath != render.old.renderedPath ||
                        stickerDao.updateRenderedPath(id, file.path) == 0
                    ) {
                        stale += file.path
                        return@forEach
                    }
                    stale += render.old.renderedPath
                    used++
                    if (render.trayPng != null) {
                        val oldTray = packDao.get(packId)?.trayIconPath
                        // No row changes when the user picked another tray sticker meanwhile.
                        if (packDao.updateTrayPath(packId, trayFile.path, id) > 0) {
                            stale += oldTray
                            trayUsed = true
                        }
                    }
                }
                if (!trayUsed) stale += trayFile.path
                if (used > 0) packDao.bumpRenderVersion(packId)
                stale
            }
            unreferenced = stale
            used
        } finally {
            unreferenced.forEach { fileStore.deleteInPack(packId, it) }
        }
    }

    private companion object {
        const val TAG = "AutoFitMigration"
        const val MAX_ATTEMPTS = 3
        val DONE = booleanPreferencesKey("auto_fit_migrated")
        val ATTEMPTS = intPreferencesKey("auto_fit_attempts")
    }
}
