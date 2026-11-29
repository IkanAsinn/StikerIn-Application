package com.ikanasinn.stikerin.feature.pack

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import com.ikanasinn.stikerin.core.testing.testPack
import com.ikanasinn.stikerin.core.testing.testSticker
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PackScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun render(
        inWhatsApp: Boolean,
        onAdd: () -> Unit = {},
        onWhatsApp: () -> Unit = {},
        onEdit: (String) -> Unit = {},
    ) {
        compose.setContent {
            StikerinTheme {
                PackContent(
                    state = PackUiState.Success(
                        pack = testPack(version = 3),
                        stickers = List(9) { testSticker("s$it", order = it) },
                        inWhatsApp = inWhatsApp,
                        isBusy = false,
                    ),
                    snackbar = SnackbarHostState(),
                    onBack = {}, onAddSticker = onAdd, onEditSticker = onEdit, onRename = { _, _ -> }, onDeletePack = {},
                    onDeleteSticker = {}, onEmojisChange = { _, _ -> }, onSetTray = {}, onReorder = {},
                    onAddToWhatsApp = onWhatsApp,
                )
            }
        }
    }

    @Test
    fun showsHeaderProgressAndAddButton() {
        var whatsApp = 0
        render(inWhatsApp = false, onWhatsApp = { whatsApp++ })
        compose.onNodeWithText("Kucing Kos").assertIsDisplayed()
        compose.onNodeWithText("oleh Saya · Statis · versi 3").assertIsDisplayed()
        compose.onNodeWithText("9 / 30 stiker").assertIsDisplayed()
        compose.onNodeWithText("Tambahkan ke WhatsApp").performClick()
        assertThat(whatsApp).isEqualTo(1)
    }

    @Test
    fun packAlreadyInWhatsApp_showsUpdateLabel() {
        render(inWhatsApp = true)
        compose.onNodeWithText("Perbarui di WhatsApp").assertIsDisplayed()
    }

    @Test
    fun stickerSheet_editOpensEditor() {
        var edited: String? = null
        render(inWhatsApp = false, onEdit = { edited = it })
        compose.onNodeWithContentDescription("Stiker 2, emoji 😀").performClick()
        compose.onNodeWithText("Edit stiker").performClick()
        assertThat(edited).isEqualTo("s1")
    }
}
