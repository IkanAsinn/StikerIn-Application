package com.ikanasinn.stikerin.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.ikanasinn.stikerin.feature.editor.EditorRoute
import com.ikanasinn.stikerin.feature.editor.editorScreen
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
            onEditSticker = { navController.navigate(EditorRoute(it)) },
        )
        newStickerScreen(
            onClose = { navController.popBackStack() },
            onSaved = { route, packId, stickerId ->
                // Continue straight to the editor so the background is removed right away.
                // Closing the editor then lands on the pack screen.
                if (route.packId == null) {
                    navController.navigate(PackRoute(packId)) {
                        popUpTo<NewStickerRoute> { inclusive = true }
                    }
                    navController.navigate(EditorRoute(stickerId, autoRemove = true))
                } else {
                    navController.navigate(EditorRoute(stickerId, autoRemove = true)) {
                        popUpTo<NewStickerRoute> { inclusive = true }
                    }
                }
            },
        )
        // Pops only the editor: a second Close/Saved event (double tap, exit animation) is a no-op
        // instead of also popping the pack screen.
        editorScreen(onDone = { navController.popBackStack<EditorRoute>(inclusive = true) })
        settingsScreen(onBack = { navController.popBackStack() })
    }
}
