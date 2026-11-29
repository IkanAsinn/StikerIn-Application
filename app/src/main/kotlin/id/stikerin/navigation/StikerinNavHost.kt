package id.stikerin.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import id.stikerin.feature.home.HomeRoute
import id.stikerin.feature.home.homeScreen
import id.stikerin.feature.pack.PackRoute
import id.stikerin.feature.pack.packScreen
import id.stikerin.feature.picker.NewStickerRoute
import id.stikerin.feature.picker.newStickerScreen
import id.stikerin.feature.settings.SettingsRoute
import id.stikerin.feature.settings.settingsScreen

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
