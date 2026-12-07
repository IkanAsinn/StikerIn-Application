package com.ikanasinn.stikerin.core.sync.work

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.concurrent.TimeUnit

/** Runs [SyncWorker] when there is a connection. */
interface SyncScheduler {
    /** True while a sync runs. */
    val isRunning: Flow<Boolean>

    /** A sync after [delaySeconds], unless one is already waiting. */
    fun syncSoon(delaySeconds: Long)

    /** A sync now, or right after the one that is running. */
    fun syncNow()

    /** A sync every few hours, to receive changes made on other phones. */
    fun schedulePeriodic()

    fun cancelAll()
}

class WorkManagerSyncScheduler(private val workManager: WorkManager) : SyncScheduler {
    override val isRunning: Flow<Boolean> = combine(
        workManager.getWorkInfosForUniqueWorkFlow(ONE_TIME),
        workManager.getWorkInfosForUniqueWorkFlow(PERIODIC),
    ) { once, periodic -> (once + periodic).any { it.state == WorkInfo.State.RUNNING } }

    override fun syncSoon(delaySeconds: Long) {
        workManager.enqueueUniqueWork(ONE_TIME, ExistingWorkPolicy.KEEP, request(delaySeconds))
    }

    override fun syncNow() {
        workManager.enqueueUniqueWork(ONE_TIME, ExistingWorkPolicy.APPEND_OR_REPLACE, request(0))
    }

    override fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
            .setConstraints(CONSTRAINTS)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancelAll() {
        workManager.cancelUniqueWork(ONE_TIME)
        workManager.cancelUniqueWork(PERIODIC)
    }

    private fun request(delaySeconds: Long) = OneTimeWorkRequestBuilder<SyncWorker>()
        .setConstraints(CONSTRAINTS)
        .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
        .build()

    private companion object {
        const val ONE_TIME = "backup-sync"
        const val PERIODIC = "backup-sync-periodic"
        const val PERIOD_HOURS = 6L
        const val BACKOFF_SECONDS = 30L
        val CONSTRAINTS = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    }
}
