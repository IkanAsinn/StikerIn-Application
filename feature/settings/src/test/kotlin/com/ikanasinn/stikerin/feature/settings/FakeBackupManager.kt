package com.ikanasinn.stikerin.feature.settings

import android.content.Intent
import com.ikanasinn.stikerin.core.sync.BackupManager
import com.ikanasinn.stikerin.core.sync.BackupState
import com.ikanasinn.stikerin.core.sync.work.SyncRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException

class FakeBackupManager(
    initial: BackupState = BackupState(
        configured = true,
        signedIn = false,
        running = false,
        pendingChanges = 0,
        record = SyncRecord(),
    ),
) : BackupManager {
    override val state = MutableStateFlow(initial)

    val signInIntent = Intent()
    var signInIntentFails = false
    var signInSucceeds = true
    var deleteFails = false
    var syncNowCalls = 0
    var signOutCalls = 0
    var deleteCalls = 0
    val completedWith = mutableListOf<Intent?>()

    /** When set, deleteBackup waits for it, so a test can look at the busy state. */
    var deleteGate: CompletableDeferred<Unit>? = null

    override fun start(scope: CoroutineScope) = Unit

    override suspend fun createSignInIntent(): Intent {
        if (signInIntentFails) throw IOException("discovery failed")
        return signInIntent
    }

    override suspend fun completeSignIn(result: Intent?): Boolean {
        completedWith += result
        if (signInSucceeds) state.update { it.copy(signedIn = true) }
        return signInSucceeds
    }

    override fun syncNow() {
        syncNowCalls++
    }

    override suspend fun signOut() {
        signOutCalls++
        state.update { it.copy(signedIn = false) }
    }

    override suspend fun deleteBackup() {
        deleteCalls++
        deleteGate?.await()
        if (deleteFails) throw IOException("offline")
        state.update { it.copy(signedIn = false) }
    }
}
