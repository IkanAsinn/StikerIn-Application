package com.ikanasinn.stikerin.feature.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun showsPacksAndWhatsAppBadge_andNewStickerButton() {
        var newSticker = 0
        var opened: String? = null
        compose.setContent {
            StikerinTheme {
                HomeContent(
                    state = HomeUiState.Success(
                        packs = listOf(
                            PackItem("p1", "Kucing Kos", 9, false, emptyList(), inWhatsApp = true),
                            PackItem("p2", "Baru", 1, false, emptyList(), inWhatsApp = false),
                        ),
                        defaultAuthor = "Saya",
                    ),
                    onOpenPack = { opened = it },
                    onNewSticker = { newSticker++ },
                    onOpenSettings = {},
                    onCreatePack = { _, _, _ -> },
                )
            }
        }
        compose.onNodeWithText("Pack kamu").assertIsDisplayed()
        compose.onNodeWithText("9 stiker · Statis").assertIsDisplayed()
        compose.onNodeWithText("1 stiker · butuh 2 lagi").assertIsDisplayed()
        compose.onNodeWithText("Di WhatsApp").assertIsDisplayed()
        compose.onNodeWithText("Stiker baru", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Kucing Kos").performClick()
        assertThat(newSticker).isEqualTo(1)
        assertThat(opened).isEqualTo("p1")
    }

    @Test
    fun emptyState_opensCreatePackDialog() {
        var created: Triple<String, String, Boolean>? = null
        compose.setContent {
            StikerinTheme(darkTheme = true) {
                HomeContent(
                    state = HomeUiState.Success(emptyList(), defaultAuthor = "Saya"),
                    onOpenPack = {}, onNewSticker = {}, onOpenSettings = {},
                    onCreatePack = { n, a, animated -> created = Triple(n, a, animated) },
                )
            }
        }
        compose.onNodeWithText("Belum ada pack").assertIsDisplayed()
        compose.onAllNodesWithText("Pack baru")[0].performClick()
        compose.onNode(hasSetTextAction() and hasText("Nama pack")).performTextInput("Gokil")
        compose.onNodeWithText("Animasi").performClick()
        compose.onNodeWithText("Buat").performClick()
        assertThat(created).isEqualTo(Triple("Gokil", "Saya", true))
    }
}
