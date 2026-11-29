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

    override suspend fun availability(): SegmentationAvailability {
        val playServices = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        if (playServices != ConnectionResult.SUCCESS) return SegmentationAvailability.Unsupported
        return try {
            if (modules.areModulesAvailable(segmenter).await().areModulesAvailable()) {
                SegmentationAvailability.Ready
            } else {
                SegmentationAvailability.NeedsDownload
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SegmentationAvailability.Unsupported
        }
    }

    override suspend fun ensureModel(onProgress: (Float?) -> Unit): Boolean = when (availability()) {
        SegmentationAvailability.Ready -> true
        SegmentationAvailability.Unsupported -> false
        SegmentationAvailability.NeedsDownload -> download(onProgress)
    }

    private suspend fun download(onProgress: (Float?) -> Unit): Boolean =
        suspendCancellableCoroutine { cont ->
            lateinit var listener: InstallStatusListener
            fun finish(ok: Boolean) {
                modules.unregisterListener(listener)
                if (cont.isActive) cont.resume(ok)
            }
            listener = InstallStatusListener { update: ModuleInstallStatusUpdate ->
                when (update.installState) {
                    InstallState.STATE_COMPLETED -> finish(true)
                    InstallState.STATE_FAILED, InstallState.STATE_CANCELED -> finish(false)
                    else -> {
                        val info = update.progressInfo
                        onProgress(
                            if (info != null && info.totalBytesToDownload > 0) {
                                info.bytesDownloaded.toFloat() / info.totalBytesToDownload
                            } else {
                                null
                            },
                        )
                    }
                }
            }
            val request = ModuleInstallRequest.Builder().addApi(segmenter).setListener(listener).build()
            modules.installModules(request)
                .addOnSuccessListener { if (it.areModulesAlreadyInstalled()) finish(true) }
                .addOnFailureListener { finish(false) }
            cont.invokeOnCancellation { modules.unregisterListener(listener) }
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
        null
    }
}
