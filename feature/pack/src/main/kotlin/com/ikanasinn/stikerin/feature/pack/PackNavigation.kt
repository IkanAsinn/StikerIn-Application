package com.ikanasinn.stikerin.feature.pack

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/** Property name must match [PackViewModel.PACK_ID_ARG]. */
@Serializable
data class PackRoute(val packId: String)

fun NavGraphBuilder.packScreen(
    onBack: () -> Unit,
    onAddSticker: (packId: String) -> Unit,
    onEditSticker: (stickerId: String) -> Unit,
) {
    composable<PackRoute> {
        PackScreen(onBack = onBack, onAddSticker = onAddSticker, onEditSticker = onEditSticker)
    }
}
