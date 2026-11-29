package com.ikanasinn.stikerin.feature.pack

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import app.cash.turbine.turbineScope
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.model.PackWithStickers
import com.ikanasinn.stikerin.core.testing.FakePackChecker
import com.ikanasinn.stikerin.core.testing.FakePackRepository
import com.ikanasinn.stikerin.core.testing.FakeStickerRepository
import com.ikanasinn.stikerin.core.testing.FakeWhatsApp
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
import com.ikanasinn.stikerin.core.testing.awaitInstance
import com.ikanasinn.stikerin.core.testing.testPack
import com.ikanasinn.stikerin.core.testing.testSticker
import com.ikanasinn.stikerin.core.whatsapp.AddToWhatsAppAction
import com.ikanasinn.stikerin.core.whatsapp.PackIssue
import com.ikanasinn.stikerin.core.whatsapp.WhatsAppContract
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PackViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val packs = FakePackRepository(
        listOf(PackWithStickers(testPack("p1"), List(3) { testSticker("s$it", order = it) })),
    )
    private val stickers = FakeStickerRepository(packs)
    private val whatsApp = FakeWhatsApp()
    private val checker = FakePackChecker()

    private fun viewModel(packId: String = "p1") = PackViewModel(
        SavedStateHandle(mapOf(PackViewModel.PACK_ID_ARG to packId)),
        packs, stickers, whatsApp, checker, main.dispatcher,
    )

    @Test
    fun uiState_showsPack_orNotFound() = runTest {
        viewModel().uiState.test {
            val state = awaitInstance<PackUiState, PackUiState.Success>()
            assertThat(state.pack.name).isEqualTo("Kucing Kos")
            assertThat(state.stickers.map { it.id }).containsExactly("s0", "s1", "s2").inOrder()
            assertThat(state.canAddMore).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
        viewModel("missing").uiState.test {
            assertThat(awaitInstance<PackUiState, PackUiState.NotFound>()).isEqualTo(PackUiState.NotFound)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun reorder_andEmojiUpdate_reachRepository() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitInstance<PackUiState, PackUiState.Success>()
            vm.reorder(listOf("s2", "s0", "s1"))
            assertThat((awaitItem() as PackUiState.Success).stickers.map { it.id })
                .containsExactly("s2", "s0", "s1").inOrder()
            vm.updateEmojis("s0", listOf("🔥"))
            assertThat((awaitItem() as PackUiState.Success).stickers.first { it.id == "s0" }.emojis)
                .containsExactly("🔥")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun updateEmojis_withEmptyList_isIgnored() = runTest {
        val vm = viewModel()
        vm.updateEmojis("s0", emptyList())
        assertThat(packs.packs.value.single().stickers.first().emojis).containsExactly("😀")
    }

    @Test
    fun addToWhatsApp_withIssues_emitsIssuesAndDoesNotLaunch() = runTest {
        checker.issues = listOf(PackIssue.TooFewStickers(2, 3))
        whatsApp.nextAction = AddToWhatsAppAction.Launch(Intent("x"))
        val vm = viewModel()
        vm.eventFlow.test {
            vm.addToWhatsApp()
            assertThat(awaitItem()).isEqualTo(PackEvent.Issues(listOf(PackIssue.TooFewStickers(2, 3))))
            expectNoEvents()
        }
    }

    @Test
    fun addToWhatsApp_validPack_launchesIntent() = runTest {
        val intent = Intent(WhatsAppContract.ACTION_ENABLE_STICKER_PACK)
        whatsApp.nextAction = AddToWhatsAppAction.Launch(intent)
        val vm = viewModel()
        vm.eventFlow.test {
            vm.addToWhatsApp()
            assertThat(awaitItem()).isEqualTo(PackEvent.LaunchWhatsApp(intent))
        }
    }

    @Test
    fun addToWhatsApp_alreadyAdded_notifiesProvider() = runTest {
        whatsApp.nextAction = AddToWhatsAppAction.AlreadyAdded
        val vm = viewModel()
        vm.eventFlow.test {
            vm.addToWhatsApp()
            assertThat(awaitItem()).isEqualTo(PackEvent.Message(PackMessage.AlreadyInWhatsApp))
        }
        assertThat(whatsApp.notified).containsExactly("p1")
    }

    @Test
    fun addToWhatsApp_notInstalled_showsMessage() = runTest {
        whatsApp.nextAction = AddToWhatsAppAction.NotInstalled
        val vm = viewModel()
        vm.eventFlow.test {
            vm.addToWhatsApp()
            assertThat(awaitItem()).isEqualTo(PackEvent.Message(PackMessage.NotInstalled))
        }
    }

    @Test
    fun whatsAppResult_mapsToMessages_andRefreshesStatus() = runTest {
        val vm = viewModel()
        turbineScope {
            val events = vm.eventFlow.testIn(backgroundScope)
            val states = vm.uiState.testIn(backgroundScope)
            states.awaitInstance<PackUiState, PackUiState.Success>()

            whatsApp.addedPacks += "p1"
            vm.onWhatsAppResult(Activity.RESULT_OK, null)
            assertThat(events.awaitItem()).isEqualTo(PackEvent.Message(PackMessage.Added))
            assertThat((states.awaitItem() as PackUiState.Success).inWhatsApp).isTrue()

            vm.onWhatsAppResult(Activity.RESULT_CANCELED, null)
            assertThat(events.awaitItem()).isEqualTo(PackEvent.Message(PackMessage.NotAdded))

            val rejected = Intent().putExtra(WhatsAppContract.EXTRA_VALIDATION_ERROR, "bad tray")
            vm.onWhatsAppResult(Activity.RESULT_CANCELED, rejected)
            assertThat(events.awaitItem()).isEqualTo(PackEvent.Rejected("bad tray"))
        }
    }

    @Test
    fun setTrayIcon_reportsResult() = runTest {
        val vm = viewModel()
        vm.eventFlow.test {
            vm.setTrayIcon("s1")
            assertThat(awaitItem()).isEqualTo(PackEvent.Message(PackMessage.TraySet))
            packs.trayResult = false
            vm.setTrayIcon("s1")
            assertThat(awaitItem()).isEqualTo(PackEvent.Message(PackMessage.TrayFailed))
        }
        assertThat(packs.trayRequests).containsExactly("p1" to "s1", "p1" to "s1")
    }

    @Test
    fun deletePack_emitsDeleted() = runTest {
        val vm = viewModel()
        vm.eventFlow.test {
            vm.deletePack()
            assertThat(awaitItem()).isEqualTo(PackEvent.Deleted)
        }
        assertThat(packs.packs.value).isEmpty()
    }
}
