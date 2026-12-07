package com.ikanasinn.stikerin.core.sync.work

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ikanasinn.stikerin.core.sync.engine.SyncCursorStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Why the last sync did not finish. */
enum class SyncError {
    /** No connection or the server did not answer; retried automatically. */
    Network,

    /** The backup quota is full. */
    QuotaFull,

    /** The sign-in expired or the account has no access: sign in again. */
    SignedOut,

    /** Some packs could not be synced; the others were. */
    SomePacksFailed,

    /** The server answered with an error. */
    Server,
}

/** What the backup section shows about the last sync. */
data class SyncRecord(
    val lastSuccessAt: Long? = null,
    val lastError: SyncError? = null,
    val usedBytes: Long? = null,
    val quotaBytes: Long? = null,
)

/** Small sync state kept between runs (DataStore). */
class SyncStatusStore(private val dataStore: DataStore<Preferences>) : SyncCursorStore {
    val record: Flow<SyncRecord> = dataStore.data.map { prefs ->
        SyncRecord(
            lastSuccessAt = prefs[LAST_SUCCESS],
            lastError = prefs[LAST_ERROR]?.let { name -> SyncError.entries.firstOrNull { it.name == name } },
            usedBytes = prefs[USED_BYTES],
            quotaBytes = prefs[QUOTA_BYTES],
        )
    }

    override suspend fun cursor(): String? = dataStore.data.first()[CURSOR]

    override suspend fun setCursor(cursor: String?) {
        dataStore.edit { prefs -> if (cursor == null) prefs.remove(CURSOR) else prefs[CURSOR] = cursor }
    }

    /** The server's id of the account the local sync state belongs to. */
    suspend fun accountId(): String? = dataStore.data.first()[ACCOUNT]

    suspend fun setAccountId(userId: String?) {
        dataStore.edit { prefs -> if (userId == null) prefs.remove(ACCOUNT) else prefs[ACCOUNT] = userId }
    }

    suspend fun recordSuccess(at: Long, error: SyncError?) {
        dataStore.edit { prefs ->
            prefs[LAST_SUCCESS] = at
            if (error == null) prefs.remove(LAST_ERROR) else prefs[LAST_ERROR] = error.name
        }
    }

    suspend fun recordError(error: SyncError) {
        dataStore.edit { prefs -> prefs[LAST_ERROR] = error.name }
    }

    suspend fun recordUsage(usedBytes: Long, quotaBytes: Long) {
        dataStore.edit { prefs ->
            prefs[USED_BYTES] = usedBytes
            prefs[QUOTA_BYTES] = quotaBytes
        }
    }

    /** Forgets the server (signed out of a deleted account, or another account signed in). */
    suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    private companion object {
        val CURSOR = stringPreferencesKey("cursor")
        val ACCOUNT = stringPreferencesKey("account_id")
        val LAST_SUCCESS = longPreferencesKey("last_success_at")
        val LAST_ERROR = stringPreferencesKey("last_error")
        val USED_BYTES = longPreferencesKey("used_bytes")
        val QUOTA_BYTES = longPreferencesKey("quota_bytes")
    }
}
