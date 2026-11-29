package com.ikanasinn.stikerin.feature.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.LayerPainter
import com.ikanasinn.stikerin.core.data.repository.AnimatedTiming
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import com.ikanasinn.stikerin.core.effects.EffectPreset
import com.ikanasinn.stikerin.core.fonts.FontCategory
import com.ikanasinn.stikerin.core.fonts.FontIds
import com.ikanasinn.stikerin.core.fonts.FontInfo
import com.ikanasinn.stikerin.core.fonts.FontOrigin
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.model.Layer
import com.ikanasinn.stikerin.core.model.TextAlign
import com.ikanasinn.stikerin.core.segmentation.AlphaMask
import com.ikanasinn.stikerin.feature.editor.canvas.LocalRect
import com.ikanasinn.stikerin.feature.editor.layers.LayerList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val text = Layer.Text(
        id = "t1", text = "Halo", fontId = "bundled:anton", sizeSp = 64f, colorArgb = Color.WHITE, bold = false,
        allCaps = true, align = TextAlign.CENTER, letterSpacingEm = 0f, lineHeight = 1.1f, curveDeg = 0f,
        outline = null, shadow = null, background = null, x = 256f, y = 400f, scale = 1f, rotationDeg = 0f,
    )

    private fun state(tab: EditorTab, layers: List<Layer> = emptyList(), selected: String? = null) = EditorUiState(
        loading = false,
        source = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888),
        mask = AlphaMask.opaque(512, 512),
        tab = tab,
        layers = layers,
        selectedLayerId = selected,
        fonts = listOf(
            FontInfo("bundled:anton", "Anton", FontCategory.Display, FontOrigin.Bundled, true),
            FontInfo(FontIds.google("Bangers"), "Bangers", FontCategory.Display, FontOrigin.Google, false),
        ),
    )

    private fun render(state: EditorUiState, actions: EditorActions) {
        compose.setContent {
            StikerinTheme {
                EditorContent(
                    state = state,
                    snackbar = SnackbarHostState(),
                    painter = LayerPainter(TypefaceResolver { Typeface.DEFAULT }),
                    layerBounds = { LocalRect(-10f, -10f, 10f, 10f) },
                    actions = actions,
                )
            }
        }
    }

    @Test
    fun tabs_switch_andAnimationIsOnlyForAnimatedStickers() {
        val tabs = mutableListOf<EditorTab>()
        render(state(EditorTab.Mask), EditorActions(onTab = { tabs += it }))
        compose.onNodeWithContentDescription("Teks").performClick()
        compose.onNodeWithContentDescription("Efek").performClick()
        compose.onNodeWithContentDescription("Animasi, hanya untuk stiker dari GIF atau video").assertIsNotEnabled()
        assertThat(tabs).containsExactly(EditorTab.Text, EditorTab.Effect).inOrder()
    }

    @Test
    fun animationTab_showsTimingFpsAndEstimate_andPicksFps() {
        val edits = mutableListOf<AnimationEdit>()
        var toggled = false
        render(
            state(EditorTab.Animation).copy(
                timing = AnimatedTiming(1_000, 3_500, 15),
                animation = AnimationUi(durationMs = 6_000, estimateBytes = 620 * 1024),
            ),
            EditorActions(onAnimationEdit = { edits += it }, onTogglePlayback = { toggled = true }),
        )
        compose.onNodeWithContentDescription("Mask, tidak tersedia: stiker animasi memakai latar asli").assertIsNotEnabled()
        compose.onNodeWithText("Durasi 2.5 dtk").assertIsDisplayed()
        compose.onNodeWithText("Perkiraan ukuran ≈ 620 KB (maks. 500 KB)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("20 fps").performScrollTo().performClick()
        compose.onNodeWithText("Putar pratinjau").performScrollTo().performClick()
        assertThat(edits).containsExactly(AnimationEdit.Fps(20))
        assertThat(toggled).isTrue()
    }

    @Test
    fun textTab_withoutSelection_offersAddText() {
        var added: String? = null
        render(state(EditorTab.Text), EditorActions(onAddText = { added = it }))
        compose.onNodeWithText("Ketuk teks di kanvas untuk memilihnya, atau tambah teks baru.").assertIsDisplayed()
        compose.onNodeWithText("Tambah teks").performClick()
        assertThat(added).isEqualTo("Teks")
    }

    @Test
    fun textTab_fontList_marksSelectedAndPicksFont() {
        val picked = mutableListOf<String>()
        render(state(EditorTab.Text, listOf(text), selected = "t1"), EditorActions(onFont = { picked += it }))
        compose.onNodeWithContentDescription("Anton, dipilih").assertIsDisplayed()
        compose.onNodeWithContentDescription("Bangers, Unduh font").performClick()
        assertThat(picked).containsExactly(FontIds.google("Bangers"))
    }

    @Test
    fun textTab_styleSubTab_togglesBold() {
        val edits = mutableListOf<TextEdit>()
        render(
            state(EditorTab.Text, listOf(text), selected = "t1").copy(textSubTab = TextSubTab.Style),
            EditorActions(onTextEdit = { edits += it }),
        )
        compose.onNodeWithContentDescription("Tebal").performScrollTo().performClick()
        assertThat(edits).containsExactly(TextEdit.Bold(true))
    }

    @Test
    fun effectTab_presetChips() {
        val presets = mutableListOf<EffectPreset>()
        render(state(EditorTab.Effect), EditorActions(onEffectPreset = { presets += it }))
        compose.onNodeWithText("Deep fried").performClick()
        compose.onNodeWithText("Teks tetap tajam").performScrollTo().assertIsDisplayed()
        assertThat(presets).containsExactly(EffectPreset.DeepFried)
    }

    @Test
    fun layerList_listsLayers_andTogglesVisibility() {
        val hidden = mutableListOf<String>()
        // The sheet itself is a separate window Robolectric does not compose, so test its content.
        compose.setContent {
            StikerinTheme {
                LayerList(listOf(text), selectedId = null, enabled = true, actions = EditorActions(onToggleLayerHidden = { hidden += it }))
            }
        }
        compose.onNodeWithText("Teks: Halo", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Sembunyikan lapisan").performClick()
        assertThat(hidden).containsExactly("t1")
    }
}
