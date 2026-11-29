package com.ikanasinn.stikerin.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.DataStoreUserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UserPreferencesRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = TestScope(UnconfinedTestDispatcher())

    private fun repository(file: File = File(tempFolder.root, "settings.preferences_pb")) =
        DataStoreUserPreferencesRepository(
            PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { file },
        )

    @Test
    fun authorName_isNullWhenNeverSet() = scope.runTest {
        assertThat(repository().authorName.first()).isNull()
    }

    @Test
    fun setAuthorName_trimsAndEmitsNewValue() = scope.runTest {
        val repo = repository()
        repo.authorName.test {
            assertThat(awaitItem()).isNull()
            repo.setAuthorName("  Tim Stikerin  ")
            assertThat(awaitItem()).isEqualTo("Tim Stikerin")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun setAuthorName_persistsToFile() = scope.runTest {
        val file = File(tempFolder.root, "persist.preferences_pb")
        repository(file).setAuthorName("Ana")
        assertThat(file.length()).isGreaterThan(0)
    }
}
