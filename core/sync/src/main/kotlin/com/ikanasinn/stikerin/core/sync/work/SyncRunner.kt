package com.ikanasinn.stikerin.core.sync.work

import com.ikanasinn.stikerin.core.data.repository.Clock
import com.ikanasinn.stikerin.core.sync.api.ApiException
import com.ikanasinn.stikerin.core.sync.api.StikerinApi
import com.ikanasinn.stikerin.core.sync.auth.AuthRepository
import com.ikanasinn.stikerin.core.sync.auth.SignedOutException
import com.ikanasinn.stikerin.core.sync.engine.SyncEngine
import kotlinx.coroutines.CancellationException
import java.io.IOException

/** How a sync run ended, for WorkManager. */
enum class RunOutcome { Done, Retry }

/** One sync run with its bookkeeping; the worker only calls [run]. */
class SyncRunner(
    private val auth: AuthRepository,
    private val engine: SyncEngine,
    private val api: StikerinApi,
    private val status: SyncStatusStore,
    private val clock: Clock,
) {
    suspend fun run(): RunOutcome {
        if (auth.account.value == null) return RunOutcome.Done
        return try {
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
            if (e.code >= SERVER_ERROR) RunOutcome.Retry else RunOutcome.Done
        } catch (e: IOException) {
            status.recordError(SyncError.Network)
            RunOutcome.Retry
        }
    }

    private suspend fun refreshUsage() {
        val me = api.me()
        status.recordUsage(me.usedBytes, me.quotaBytes)
    }

    private companion object {
        const val SERVER_ERROR = 500
    }
}
