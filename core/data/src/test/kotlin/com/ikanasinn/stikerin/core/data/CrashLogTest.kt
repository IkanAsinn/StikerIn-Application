package com.ikanasinn.stikerin.core.data

import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.diagnostics.CrashLog
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CrashLogTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun write_thenRead_keepsTheLastCrashOnly() {
        val log = CrashLog(temp.root.resolve("crash/last.txt"))
        assertThat(log.read()).isNull()

        log.write("1.0.2", "main", IllegalStateException("first"))
        log.write("1.0.2", "main", IllegalArgumentException("second"))

        val report = log.read()!!
        assertThat(report).startsWith("Stikerin 1.0.2")
        assertThat(report).contains("IllegalArgumentException: second")
        assertThat(report).doesNotContain("first")
        log.clear()
        assertThat(log.read()).isNull()
    }
}
