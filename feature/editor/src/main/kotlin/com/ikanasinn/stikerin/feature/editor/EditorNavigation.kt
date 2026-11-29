package com.ikanasinn.stikerin.feature.editor

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/**
 * Property names must match [EditorViewModel.STICKER_ID_ARG] and [EditorViewModel.AUTO_REMOVE_ARG].
 * [autoRemove] runs background removal right away (for a sticker fresh from the picker).
 */
@Serializable
data class EditorRoute(val stickerId: String, val autoRemove: Boolean = false)

fun NavGraphBuilder.editorScreen(onDone: () -> Unit) {
    composable<EditorRoute> {
        EditorScreen(onDone = onDone)
    }
}
