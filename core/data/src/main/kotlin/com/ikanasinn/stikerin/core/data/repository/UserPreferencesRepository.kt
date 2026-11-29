package com.ikanasinn.stikerin.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

interface UserPreferencesRepository {
    /** Default author for new packs; null when never set. */
    val authorName: Flow<String?>
    suspend fun setAuthorName(name: String)
}

class DataStoreUserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : UserPreferencesRepository {
    override val authorName: Flow<String?> = dataStore.data.map { it[AUTHOR_NAME] }

    override suspend fun setAuthorName(name: String) {
        dataStore.edit { it[AUTHOR_NAME] = name.trim() }
    }

    private companion object {
        val AUTHOR_NAME = stringPreferencesKey("author_name")
    }
}
