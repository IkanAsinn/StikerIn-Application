package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import android.net.Uri
import com.ikanasinn.stikerin.feature.editor.image.LayerImageLoader

class FakeLayerImageLoader : LayerImageLoader {
    /** Returned for every load; null simulates a picture that cannot be decoded. */
    var bitmap: Bitmap? = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GREEN) }
    val loadedPaths = mutableListOf<String>()

    override suspend fun fromUri(uri: Uri): Bitmap? = bitmap

    override suspend fun fromFile(path: String): Bitmap? {
        loadedPaths += path
        return bitmap
    }
}
