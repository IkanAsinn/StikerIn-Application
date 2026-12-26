package com.ikanasinn.stikerin

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import com.ikanasinn.stikerin.core.data.repository.AutoFitMigration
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

    /** Lazy: creating it reads and decrypts the stored sign-in, which must not run on the main thread. */
    @Inject lateinit var backup: dagger.Lazy<BackupManager>

    @Inject lateinit var idMigration: LegacyIdMigration

    @Inject lateinit var autoFitMigration: AutoFitMigration

    /** Lives as long as the process: the backup watches for changes while the app runs. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        crashLog.install(version.orEmpty())
        appScope.launch {
            // Before any screen or backup sync touches a pack (both wait for it to finish). A
            // pack that fails keeps its ids until the next start.
            runCatching { idMigration.run() }
            backup.get().start(appScope)
            // Last and in the background: it renders every older static sticker once.
            runCatching { autoFitMigration.run() }
        }
    }
}
