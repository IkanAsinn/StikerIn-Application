package id.stikerin.feature.settings

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import id.stikerin.core.testing.FakeUserPreferences
import id.stikerin.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun authorName_neverSet_emitsEmptyString() = runTest {
        val vm = SettingsViewModel(FakeUserPreferences(null))
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun authorName_emitsStoredValue() = runTest {
        val vm = SettingsViewModel(FakeUserPreferences("Tim Stikerin"))
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("Tim Stikerin")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun saveAuthor_persistsAndUpdatesState() = runTest {
        val prefs = FakeUserPreferences("Lama")
        val vm = SettingsViewModel(prefs)
        vm.authorName.test {
            assertThat(awaitItem()).isEqualTo("Lama")
            vm.saveAuthor("Baru")
            assertThat(awaitItem()).isEqualTo("Baru")
            cancelAndIgnoreRemainingEvents()
        }
    }
}
