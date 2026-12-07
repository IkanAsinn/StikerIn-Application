package com.ikanasinn.stikerin.core.sync.work

import com.ikanasinn.stikerin.core.data.repository.Clock
import com.ikanasinn.stikerin.core.data.sync.PackSyncStore
import com.ikanasinn.stikerin.core.sync.api.ApiException
import com.ikanasinn.stikerin.core.sync.api.StikerinApi
import com.ikanasinn.stikerin.core.sync.auth.AuthRepository
import com.ikanasinn.stikerin.core.sync.auth.SignedOutException
import com.ikanasinn.stikerin.core.sync.engine.SyncEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** How a sync run ended, for WorkManager. */
enum class RunOutcome { Done, Retry }

/**
 * One sync run with its bookkeeping; the worker only calls [run]. There is one runner per
 * process and runs never overlap: the one-time and the periodic work may start together.
 */
class SyncRunner(
    private val auth: AuthRepository,
    private val engine: SyncEngine,
    private val api: StikerinApi,
    private val store: PackSyncStore,
    private val status: SyncStatusStore,
    private val clock: Clock,
    /** True once packs from older app versions have their new ids; nothing syncs before. */
    private val packsReady: StateFlow<Boolean>,
) {
    private val mutex = Mutex()

    suspend fun run(): RunOutcome {
        packsReady.first { it }
        return mutex.withLock { runAlone() }
    }

    private suspend fun runAlone(): RunOutcome {
        if (auth.account.value == null) return RunOutcome.Done
        return try {
            val me = api.me()
            forgetServerIfAnotherAccount(me.id)
            val report = engine.sync()
            refreshUsage()
            status.recordSuccess(clock.now(), if (report.failed > 0) SyncError.SomePacksFailed else null)
            RunOutcome.Done
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignedOutException) {
            status.recordError(SyncError.SignedOut)
            RunOutcome.Done
        } catch (e: ApiException.QuotaExceeded) {
            status.recordError(SyncError.QuotaFull)
            runCatching { refreshUsage() }
            RunOutcome.Done
        } catch (e: ApiException.Unauthorized) {
            status.recordError(SyncError.SignedOut)
            RunOutcome.Done
        } catch (e: ApiException.Forbidden) {
            status.recordError(SyncError.SignedOut)
            RunOutcome.Done
        } catch (e: ApiException) {
            status.recordError(SyncError.Server)
            if (e.code == TOO_MANY_REQUESTS || e.code >= SERVER_ERROR) RunOutcome.Retry else RunOutcome.Done
        } catch (e: IOException) {
            status.recordError(SyncError.Network)
            RunOutcome.Retry
        }
    }

    /**
     * The phone's sync state belongs to one server account. Signed in with another one (known by
     * the server's user id, which every phone of an account shares), every pack is new to it.
     */
    private suspend fun forgetServerIfAnotherAccount(userId: String) {
        if (status.accountId() == userId) return
        store.resetSyncState()
        status.clear()
        status.setAccountId(userId)
    }

    private suspend fun refreshUsage() {
        val me = api.me()
        status.recordUsage(me.usedBytes, me.quotaBytes)
    }

    private companion object {
        const val TOO_MANY_REQUESTS = 429
        const val SERVER_ERROR = 500
    }
}
