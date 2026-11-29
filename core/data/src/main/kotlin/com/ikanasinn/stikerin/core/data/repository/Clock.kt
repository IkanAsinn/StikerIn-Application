package com.ikanasinn.stikerin.core.data.repository

import javax.inject.Inject

/** Wall clock, replaceable in tests. */
open class Clock @Inject constructor() {
    open fun now(): Long = System.currentTimeMillis()
}
