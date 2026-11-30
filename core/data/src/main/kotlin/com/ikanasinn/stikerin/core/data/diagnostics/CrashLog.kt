package com.ikanasinn.stikerin.core.data.diagnostics

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the stack trace of the last crash on the phone (nothing is sent anywhere), so the user
 * can copy it from Pengaturan and report it. Only the most recent crash is kept.
 */
@Singleton
class CrashLog(private val file: File) {
    @Inject constructor(@ApplicationContext context: Context) : this(File(context.filesDir, "crash/last.txt"))

    /** Records uncaught exceptions, then hands them to the previous handler (which ends the app). */
    fun install(versionName: String) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(versionName, thread.name, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    internal fun write(versionName: String, threadName: String, error: Throwable) {
        file.parentFile?.mkdirs()
        val header = "Stikerin $versionName, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
            "${Build.MANUFACTURER} ${Build.MODEL}, thread $threadName\n\n"
        file.writeText(header + error.stackTraceToString().take(MAX_CHARS))
    }

    /** The last crash report, or null when there is none. */
    fun read(): String? = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()

    fun clear() {
        file.delete()
    }

    private companion object {
        const val MAX_CHARS = 20_000
    }
}
