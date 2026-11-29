package com.ikanasinn.stikerin.feature.picker

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable

/** [packId] null = choose the pack when saving. Name must match [NewStickerViewModel.PACK_ID_ARG]. */
@Serializable
data class NewStickerRoute(val packId: String? = null)

fun NavGraphBuilder.newStickerScreen(
    onClose: () -> Unit,
    onSaved: (route: NewStickerRoute, packId: String, stickerId: String) -> Unit,
) {
    composable<NewStickerRoute> { entry ->
        val route = entry.toRoute<NewStickerRoute>()
        NewStickerScreen(onClose = onClose, onSaved = { packId, stickerId -> onSaved(route, packId, stickerId) })
    }
}
