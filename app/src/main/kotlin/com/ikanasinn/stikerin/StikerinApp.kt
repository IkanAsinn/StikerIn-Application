package com.ikanasinn.stikerin

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import com.ikanasinn.stikerin.core.data.repository.LegacyIdMigration
import com.ikanasinn.stikerin.core.sync.BackupManager
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class StikerinApp : Application(), Configuration.Provider {
    @Inject lateinit var crashLog: CrashLog

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var backup: BackupManager

    @Inject lateinit var idMigration: LegacyIdMigration

    /** Lives as long as the process: the backup watches for changes while the app runs. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        crashLog.install(version.orEmpty())
        appScope.launch {
            // Before the first backup sync: the server only takes UUIDv7 ids. A failed pack is
            // tried again on the next start.
            runCatching { idMigration.run() }
            backup.start(appScope)
        }
    }
}
