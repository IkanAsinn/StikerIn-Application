package com.ikanasinn.stikerin.core.sync

import android.content.Intent
import com.ikanasinn.stikerin.core.data.sync.PackSyncStore
import com.ikanasinn.stikerin.core.sync.api.StikerinApi
import com.ikanasinn.stikerin.core.sync.auth.AuthRepository
import com.ikanasinn.stikerin.core.sync.work.SyncRecord
import com.ikanasinn.stikerin.core.sync.work.SyncScheduler
import com.ikanasinn.stikerin.core.sync.work.SyncStatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart

/** What the backup section of the settings shows. */
data class BackupState(
    /** False when this build has no server configured: the backup cannot be used. */
    val configured: Boolean,
    val signedIn: Boolean,
    val running: Boolean,
    /** Packs changed or deleted on this phone and not on the server yet. */
    val pendingChanges: Int,
    val record: SyncRecord,
)

/** The optional backup, as the app and the settings screen use it. */
interface BackupManager {
    val state: Flow<BackupState>

    /** Starts automatic syncing while signed in. Call once, from the Application. */
    fun start(scope: CoroutineScope)

    suspend fun createSignInIntent(): Intent

    /** Finishes sign-in and starts the first sync. Returns false if sign-in failed. */
    suspend fun completeSignIn(result: Intent?): Boolean

    fun syncNow()

    /** Stops syncing. Packs stay on this phone and on the server. */
    suspend fun signOut()

    /** Deletes the account and all backed-up packs on the server, then signs out. Packs on this phone stay. */
    suspend fun deleteBackup()
}

class DefaultBackupManager(
    private val config: SyncConfig,
    private val auth: AuthRepository,
    private val store: PackSyncStore,
    private val status: SyncStatusStore,
    private val scheduler: SyncScheduler,
    private val api: StikerinApi,
) : BackupManager {

    override val state: Flow<BackupState> = combine(
        auth.account,
        scheduler.isRunning.onStart { emit(false) },
        store.observePendingChangeCount(),
        status.record,
    ) { account, running, pending, record ->
        BackupState(
            configured = config.isConfigured,
            signedIn = account != null,
            running = running,
            pendingChanges = pending,
            record = record,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    override fun start(scope: CoroutineScope) {
        if (!config.isConfigured) return
        auth.account
            .flatMapLatest { account ->
                if (account == null) return@flatMapLatest emptyFlow()
                scheduler.schedulePeriodic()
                // At start: pull what other phones changed. Then after every local change.
                scheduler.syncSoon(0)
                store.observePendingChangeCount().filter { it > 0 }.debounce(CHANGE_DEBOUNCE_MS)
            }
            .onEach { scheduler.syncSoon(0) }
            .launchIn(scope)
    }

    override suspend fun createSignInIntent(): Intent = auth.createSignInIntent()

    override suspend fun completeSignIn(result: Intent?): Boolean {
        if (!auth.completeSignIn(result)) return false
        // The sync itself checks the account first (see SyncRunner) and forgets the old server
        // if it is another one, so no sync can start with the previous account's state.
        scheduler.syncNow()
        return true
    }

    override fun syncNow() {
        scheduler.syncNow()
    }

    override suspend fun signOut() {
        scheduler.cancelAll()
        auth.signOut()
    }

    override suspend fun deleteBackup() {
        scheduler.cancelAll()
        try {
            api.deleteAccount()
        } catch (e: Exception) {
            // Still signed in: keep syncing as before.
            scheduler.schedulePeriodic()
            throw e
        }
        store.resetSyncState()
        status.clear()
        auth.signOut()
    }

    private companion object {
        /** Edits come in bursts; wait for a quiet moment before syncing. */
        const val CHANGE_DEBOUNCE_MS = 20_000L
    }
}
