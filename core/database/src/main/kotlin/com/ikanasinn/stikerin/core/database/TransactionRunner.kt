package com.ikanasinn.stikerin.core.database

import androidx.room.withTransaction
import javax.inject.Inject

/** Runs a block of DAO calls atomically. An interface so repositories stay testable. */
interface TransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

class RoomTransactionRunner @Inject constructor(
    private val db: StikerinDatabase,
) : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = db.withTransaction { block() }
}
