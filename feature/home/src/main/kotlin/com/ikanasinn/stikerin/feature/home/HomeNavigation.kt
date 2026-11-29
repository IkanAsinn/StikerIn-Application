package com.ikanasinn.stikerin.feature.home

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

fun NavGraphBuilder.homeScreen(
    onOpenPack: (String) -> Unit,
    onNewSticker: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    composable<HomeRoute> {
        HomeScreen(onOpenPack = onOpenPack, onNewSticker = onNewSticker, onOpenSettings = onOpenSettings)
    }
}
