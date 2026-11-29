package com.ikanasinn.stikerin.feature.home

import app.cash.turbine.test
import app.cash.turbine.turbineScope
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.testing.FakePackRepository
import com.ikanasinn.stikerin.core.testing.FakeUserPreferences
import com.ikanasinn.stikerin.core.testing.FakeWhatsApp
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
import com.ikanasinn.stikerin.core.testing.awaitInstance
import com.ikanasinn.stikerin.core.testing.testPack
import com.ikanasinn.stikerin.core.testing.testSticker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val packs = FakePackRepository(
        listOf(
            PackWithStickers(testPack("p1"), List(5) { testSticker("s$it", order = it) }),
            PackWithStickers(testPack("p2", name = "Kosong"), emptyList()),
        ),
    )
    private val prefs = FakeUserPreferences("Saya")
    private val whatsApp = FakeWhatsApp()

    private fun viewModel() = HomeViewModel(packs, prefs, whatsApp, main.dispatcher)

    @Test
    fun uiState_mapsPacks() = runTest {
        viewModel().uiState.test {
            val state = awaitInstance<HomeUiState, HomeUiState.Success>()
            assertThat(state.defaultAuthor).isEqualTo("Saya")
            assertThat(state.packs.map { it.id }).containsExactly("p1", "p2").inOrder()
            val first = state.packs[0]
            assertThat(first.stickerCount).isEqualTo(5)
            assertThat(first.thumbnails).containsExactly("/s0.webp", "/s1.webp", "/s2.webp", "/s3.webp").inOrder()
            assertThat(first.inWhatsApp).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun refreshWhatsAppStatus_marksAddedPacks() = runTest {
        whatsApp.addedPacks += "p2"
        val vm = viewModel()
        vm.uiState.test {
            awaitInstance<HomeUiState, HomeUiState.Success>()
            vm.refreshWhatsAppStatus()
            val state = awaitItem() as HomeUiState.Success
            assertThat(state.packs.associate { it.id to it.inWhatsApp }).containsExactly("p1", false, "p2", true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun createPack_emitsOpenPackAndStoresFirstAuthor() = runTest {
        val emptyPrefs = FakeUserPreferences(null)
        val vm = HomeViewModel(packs, emptyPrefs, whatsApp, main.dispatcher)
        turbineScope {
            val events = vm.eventFlow.testIn(backgroundScope)
            vm.createPack("Baru", "Tim", animated = true)
            val event = events.awaitItem() as HomeEvent.OpenPack
            assertThat(packs.packs.value.single { it.pack.id == event.packId }.pack.isAnimated).isTrue()
            assertThat(emptyPrefs.authorName.first()).isEqualTo("Tim")
            events.cancelAndIgnoreRemainingEvents()
        }
    }
}
