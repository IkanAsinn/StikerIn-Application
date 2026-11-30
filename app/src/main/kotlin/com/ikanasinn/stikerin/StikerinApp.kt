package com.ikanasinn.stikerin

import android.app.Application
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class StikerinApp : Application() {
    @Inject lateinit var crashLog: CrashLog

    override fun onCreate() {
        super.onCreate()
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        crashLog.install(version.orEmpty())
    }
}
