package com.ikanasinn.stikerin.core.segmentation

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * ML Kit Subject Segmentation (on-device). The model is an optional Google Play services module,
 * downloaded once through [ModuleInstall]; after that it works offline. No image leaves the phone.
 */
@Singleton
class MlKitSubjectSegmenter @Inject constructor(
    @ApplicationContext private val context: Context,
) : SubjectSegmenterGateway {

    private val segmenter: SubjectSegmenter by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build(),
        )
    }

    private val modules by lazy { ModuleInstall.getClient(context) }

    @Volatile
    override var lastError: String? = null
        private set

    /** Remembers [e] for [lastError]; Play services failures carry their status code in the message. */
    private fun record(step: String, e: Throwable) {
        lastError = "$step: ${e.javaClass.simpleName}: ${e.message}"
    }

    override suspend fun availability(): SegmentationAvailability {
        val playServices = try {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        } catch (e: Exception) {
            record("play services", e)
            return SegmentationAvailability.Unsupported
        } catch (e: LinkageError) {
            record("play services", e)
            return SegmentationAvailability.Unsupported
        }
        // Only a phone without Play services is a dead end. An outdated or updating Play services,
        // or a failed check, is worth a download attempt: the user can retry if that fails too.
        if (playServices in NO_PLAY_SERVICES) {
            lastError = "Play services: status $playServices"
            return SegmentationAvailability.Unsupported
        }
        return try {
            if (modules.areModulesAvailable(segmenter).await().areModulesAvailable()) {
                SegmentationAvailability.Ready
            } else {
                SegmentationAvailability.NeedsDownload
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            record("check", e)
            SegmentationAvailability.NeedsDownload
        } catch (e: LinkageError) {
            // A Play services class missing from this build or phone: nothing to download.
            record("check", e)
            SegmentationAvailability.Unsupported
        }
    }

    override suspend fun ensureModel(onProgress: (Float?) -> Unit): Boolean = when (availability()) {
        SegmentationAvailability.Ready -> true
        SegmentationAvailability.Unsupported -> false
        // Play services can hold a download back (no network, waiting for Wi-Fi) without ever
        // reporting it; give up after a while so the user gets "Coba lagi" instead of a spinner.
        SegmentationAvailability.NeedsDownload -> try {
            withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) { download(onProgress) }
                ?: false.also { lastError = "download: timed out" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Play services can also throw right away (e.g. an API it does not offer on this phone).
            record("download", e)
            false
        } catch (e: LinkageError) {
            record("download", e)
            false
        }
    }

    private suspend fun download(onProgress: (Float?) -> Unit): Boolean =
        suspendCancellableCoroutine { cont ->
            lateinit var listener: InstallStatusListener
            // Runs on Play services callbacks and in the cancellation handler, where an exception
            // would crash the app instead of reaching the caller.
            fun unregister() {
                try {
                    modules.unregisterListener(listener)
                } catch (e: Exception) {
                    record("unregister", e)
                }
            }
            fun finish(ok: Boolean) {
                unregister()
                if (cont.isActive) cont.resume(ok)
            }
            listener = InstallStatusListener { update: ModuleInstallStatusUpdate ->
                when (update.installState) {
                    InstallState.STATE_COMPLETED -> finish(true)
                    InstallState.STATE_FAILED, InstallState.STATE_CANCELED -> {
                        lastError = "download: state ${update.installState}, error ${update.errorCode}"
                        finish(false)
                    }
                    else -> {
                        val info = update.progressInfo
                        val fraction = if (info != null && info.totalBytesToDownload > 0) {
                            info.bytesDownloaded.toFloat() / info.totalBytesToDownload
                        } else {
                            null
                        }
                        try {
                            onProgress(fraction)
                        } catch (e: Exception) {
                            record("progress", e)
                        }
                    }
                }
            }
            val request = ModuleInstallRequest.Builder().addApi(segmenter).setListener(listener).build()
            modules.installModules(request)
                .addOnSuccessListener { if (it.areModulesAlreadyInstalled()) finish(true) }
                .addOnFailureListener {
                    record("download", it)
                    finish(false)
                }
            cont.invokeOnCancellation { unregister() }
        }

    override suspend fun segment(bitmap: Bitmap): AlphaMask? = try {
        val result = segmenter.process(InputImage.fromBitmap(bitmap, 0)).await()
        val buffer = result.foregroundConfidenceMask
        val size = bitmap.width * bitmap.height
        if (buffer == null || buffer.capacity() != size) {
            null
        } else {
            withContext(Dispatchers.Default) {
                buffer.rewind()
                val confidence = FloatArray(size).also { buffer.get(it) }
                // Raw mask: edges are refined at render time (MaskOps.refineEdges), like brush edits.
                MaskOps.fromConfidence(confidence, bitmap.width, bitmap.height)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        record("segment", e)
        null
    } catch (e: OutOfMemoryError) {
        record("segment", e)
        null
    } catch (e: LinkageError) {
        record("segment", e)
        null
    }

    private companion object {
        val NO_PLAY_SERVICES = setOf(ConnectionResult.SERVICE_MISSING, ConnectionResult.SERVICE_INVALID)
        const val DOWNLOAD_TIMEOUT_MS = 3 * 60 * 1000L
    }
}
