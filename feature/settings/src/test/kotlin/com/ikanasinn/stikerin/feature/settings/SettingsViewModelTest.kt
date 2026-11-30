package com.ikanasinn.stikerin.feature.settings

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import com.ikanasinn.stikerin.core.testing.FakeUserPreferences
import com.ikanasinn.stikerin.core.testing.MainDispatcherRule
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
        val vm = SettingsViewModel(FakeUserPreferences(null), crashLog)
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun authorName_emitsStoredValue() = runTest {
        val vm = SettingsViewModel(FakeUserPreferences("Tim Stikerin"), crashLog)
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("Tim Stikerin")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun saveAuthor_persistsAndUpdatesState() = runTest {
        val prefs = FakeUserPreferences("Lama")
        val vm = SettingsViewModel(prefs, crashLog)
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
        val vm = SettingsViewModel(FakeUserPreferences(null), crashLog)
        assertThat(vm.crashReport.value).contains("boom")

        vm.clearCrashReport()

        assertThat(vm.crashReport.value).isNull()
        assertThat(crashFile.exists()).isFalse()
    }

    @Test
    fun crashReport_noneWhenTheAppNeverCrashed() {
        assertThat(SettingsViewModel(FakeUserPreferences(null), crashLog).crashReport.value).isNull()
    }
}
