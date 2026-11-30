package com.ikanasinn.stikerin.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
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
    // One transition set for every screen. The back button and the system back gesture (predictive
    // back seeks the pop transitions) then animate the same way.
    NavHost(
        navController = navController,
        startDestination = HomeRoute,
        enterTransition = { forward() },
        exitTransition = { forwardExit() },
        popEnterTransition = { backward() },
        popExitTransition = { backwardExit() },
    ) {
        homeScreen(
            onOpenPack = { navController.navigate(PackRoute(it)) { launchSingleTop = true } },
            onNewSticker = { navController.navigate(NewStickerRoute()) { launchSingleTop = true } },
            onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } },
        )
        packScreen(
            // Pops only the pack screen, so a double tap on back never pops Home too.
            onBack = { navController.popBackStack<PackRoute>(inclusive = true) },
            onAddSticker = { navController.navigate(NewStickerRoute(it)) },
            onEditSticker = { navController.navigate(EditorRoute(it)) },
        )
        newStickerScreen(
            onClose = { navController.popBackStack<NewStickerRoute>(inclusive = true) },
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
        settingsScreen(onBack = { navController.popBackStack<SettingsRoute>(inclusive = true) })
    }
}

private const val TRANSITION_MS = 300
private const val SLIDE_DIVISOR = 5

private fun <T> spec() = tween<T>(TRANSITION_MS, easing = FastOutSlowInEasing)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.forward(): EnterTransition =
    slideInHorizontally(spec()) { it / SLIDE_DIVISOR } + fadeIn(spec())

private fun AnimatedContentTransitionScope<NavBackStackEntry>.forwardExit(): ExitTransition =
    slideOutHorizontally(spec()) { -it / SLIDE_DIVISOR } + fadeOut(spec())

private fun AnimatedContentTransitionScope<NavBackStackEntry>.backward(): EnterTransition =
    slideInHorizontally(spec()) { -it / SLIDE_DIVISOR } + fadeIn(spec())

private fun AnimatedContentTransitionScope<NavBackStackEntry>.backwardExit(): ExitTransition =
    slideOutHorizontally(spec()) { it / SLIDE_DIVISOR } + fadeOut(spec())
