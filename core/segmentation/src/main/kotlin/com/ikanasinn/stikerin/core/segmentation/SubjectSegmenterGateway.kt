package com.ikanasinn.stikerin.core.segmentation

import android.graphics.Bitmap

enum class SegmentationAvailability {
    /** Model installed, segmentation runs offline. */
    Ready,

    /** Google Play services is there but the model still has to be downloaded once. */
    NeedsDownload,

    /** No (usable) Google Play services: only the manual brush is available. */
    Unsupported,
}

/** On-device background removal. An interface so ViewModels can be tested with a fake. */
interface SubjectSegmenterGateway {
    suspend fun availability(): SegmentationAvailability

    /**
     * Makes sure the model is installed, downloading it if needed. [onProgress] receives 0..1, or
     * null while the size is unknown. Returns false if it cannot be installed.
     */
    suspend fun ensureModel(onProgress: (Float?) -> Unit = {}): Boolean

    /** The subject mask for [bitmap] (same size, edges not yet refined), or null if segmentation failed. */
    suspend fun segment(bitmap: Bitmap): AlphaMask?

    /** What went wrong in the last failed call, shown to the user so they can report it. */
    val lastError: String? get() = null
}
