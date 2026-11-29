package com.ikanasinn.stikerin.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.ikanasinn.stikerin.feature.home.HomeRoute
import com.ikanasinn.stikerin.feature.home.homeScreen
import com.ikanasinn.stikerin.feature.pack.PackRoute
import com.ikanasinn.stikerin.feature.pack.packScreen
import com.ikanasinn.stikerin.feature.picker.NewStickerRoute
import com.ikanasinn.stikerin.feature.picker.newStickerScreen
import com.ikanasinn.stikerin.feature.settings.SettingsRoute
import com.ikanasinn.stikerin.feature.settings.settingsScreen

@Composable
fun StikerinNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = HomeRoute) {
        homeScreen(
            onOpenPack = { navController.navigate(PackRoute(it)) { launchSingleTop = true } },
            onNewSticker = { navController.navigate(NewStickerRoute()) },
            onOpenSettings = { navController.navigate(SettingsRoute) },
        )
        packScreen(
            onBack = { navController.popBackStack() },
            onAddSticker = { navController.navigate(NewStickerRoute(it)) },
        )
        newStickerScreen(
            onClose = { navController.popBackStack() },
            onSaved = { route, packId ->
                if (route.packId != null) {
                    // Opened from the pack screen: go back to it.
                    navController.popBackStack()
                } else {
                    navController.navigate(PackRoute(packId)) {
                        popUpTo<NewStickerRoute> { inclusive = true }
                    }
                }
            },
        )
        settingsScreen(onBack = { navController.popBackStack() })
    }
}
