package com.ikanasinn.stikerin.core.testing

import app.cash.turbine.ReceiveTurbine

/** Skips items until one matches [predicate] (e.g. past an initial Loading state). */
suspend inline fun <T, reified R : T> ReceiveTurbine<T>.awaitInstance(): R {
    while (true) {
        val item = awaitItem()
        if (item is R) return item
    }
}
