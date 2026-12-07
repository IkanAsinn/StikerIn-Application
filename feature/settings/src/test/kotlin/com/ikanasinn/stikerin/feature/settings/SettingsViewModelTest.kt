package com.ikanasinn.stikerin.feature.settings

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import com.ikanasinn.stikerin.core.testing.FakeUserPreferences
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val temp = TemporaryFolder()

    private val crashFile by lazy { temp.root.resolve("crash/last.txt") }
    private val crashLog by lazy { CrashLog(crashFile) }

    @Test
    fun authorName_neverSet_emitsEmptyString() = runTest {
        val vm = SettingsViewModel(FakeUserPreferences(null), crashLog, FakeBackupManager())
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun authorName_emitsStoredValue() = runTest {
        val vm = SettingsViewModel(FakeUserPreferences("Tim Stikerin"), crashLog, FakeBackupManager())
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("Tim Stikerin")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun saveAuthor_persistsAndUpdatesState() = runTest {
        val prefs = FakeUserPreferences("Lama")
        val vm = SettingsViewModel(prefs, crashLog, FakeBackupManager())
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("Lama")
            vm.saveAuthor("Baru")
            assertThat(awaitItem()).isEqualTo("Baru")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun crashReport_isShownUntilCleared() {
        crashFile.parentFile!!.mkdirs()
        crashFile.writeText("java.lang.IllegalStateException: boom")
        val vm = SettingsViewModel(FakeUserPreferences(null), crashLog, FakeBackupManager())
        assertThat(vm.crashReport.value).contains("boom")

        vm.clearCrashReport()

        assertThat(vm.crashReport.value).isNull()
        assertThat(crashFile.exists()).isFalse()
    }

    @Test
    fun crashReport_noneWhenTheAppNeverCrashed() {
        assertThat(SettingsViewModel(FakeUserPreferences(null), crashLog, FakeBackupManager()).crashReport.value).isNull()
    }

    private val backup = FakeBackupManager()
    private fun backupViewModel() = SettingsViewModel(FakeUserPreferences(null), crashLog, backup)

    @Test
    fun backupState_followsTheManager() = runTest {
        val vm = backupViewModel()
        vm.backupState.test {
            assertThat(awaitItem()!!.signedIn).isFalse()
            backup.state.value = backup.state.value.copy(signedIn = true, pendingChanges = 3)
            val state = awaitItem()!!
            assertThat(state.signedIn).isTrue()
            assertThat(state.pendingChanges).isEqualTo(3)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun signIn_launchesTheSignInPage_thenCompletesWithItsResult() = runTest {
        val vm = backupViewModel()
        vm.eventFlow.test {
            vm.signIn()
            val launch = awaitItem() as SettingsEvent.LaunchSignIn
            assertThat(launch.intent).isSameInstanceAs(backup.signInIntent)

            val result = android.content.Intent()
            vm.onSignInResult(result)
            assertThat(backup.completedWith).containsExactly(result)
            assertThat(backup.state.value.signedIn).isTrue()
            expectNoEvents()
        }
        assertThat(vm.backupBusy.value).isFalse()
    }

    @Test
    fun signIn_whenTheSignInPageCannotBePrepared_showsAMessage() = runTest {
        backup.signInIntentFails = true
        val vm = backupViewModel()
        vm.eventFlow.test {
            vm.signIn()
            assertThat(awaitItem()).isEqualTo(SettingsEvent.Message(BackupMessage.SignInFailed))
        }
    }

    @Test
    fun signInResult_cancelledOrRefused_showsAMessage() = runTest {
        backup.signInSucceeds = false
        val vm = backupViewModel()
        vm.eventFlow.test {
            vm.onSignInResult(null)
            assertThat(awaitItem()).isEqualTo(SettingsEvent.Message(BackupMessage.SignInFailed))
            vm.onSignInResult(android.content.Intent())
            assertThat(awaitItem()).isEqualTo(SettingsEvent.Message(BackupMessage.SignInFailed))
        }
        // A closed sign-in page never reaches the manager.
        assertThat(backup.completedWith).hasSize(1)
    }

    @Test
    fun syncNow_asksTheManager() {
        val vm = backupViewModel()
        vm.syncNow()
        assertThat(backup.syncNowCalls).isEqualTo(1)
    }

    @Test
    fun signOut_signsOutAndSaysPacksStay() = runTest {
        backup.state.value = backup.state.value.copy(signedIn = true)
        val vm = backupViewModel()
        vm.eventFlow.test {
            vm.signOut()
            assertThat(awaitItem()).isEqualTo(SettingsEvent.Message(BackupMessage.SignedOut))
        }
        assertThat(backup.signOutCalls).isEqualTo(1)
        assertThat(backup.state.value.signedIn).isFalse()
    }

    @Test
    fun deleteBackup_isBusyUntilDone_andIgnoresTaps() = runTest {
        val gate = CompletableDeferred<Unit>()
        backup.deleteGate = gate
        val vm = backupViewModel()
        vm.eventFlow.test {
            vm.deleteBackup()
            assertThat(vm.backupBusy.value).isTrue()
            vm.deleteBackup()
            vm.signOut()

            gate.complete(Unit)
            assertThat(awaitItem()).isEqualTo(SettingsEvent.Message(BackupMessage.BackupDeleted))
            expectNoEvents()
        }
        assertThat(backup.deleteCalls).isEqualTo(1)
        assertThat(backup.signOutCalls).isEqualTo(0)
        assertThat(vm.backupBusy.value).isFalse()
    }

    @Test
    fun deleteBackup_failing_showsAMessage() = runTest {
        backup.deleteFails = true
        val vm = backupViewModel()
        vm.eventFlow.test {
            vm.deleteBackup()
            assertThat(awaitItem()).isEqualTo(SettingsEvent.Message(BackupMessage.DeleteFailed))
        }
        assertThat(vm.backupBusy.value).isFalse()
    }
}
