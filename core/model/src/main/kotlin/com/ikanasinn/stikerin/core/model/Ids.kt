package com.ikanasinn.stikerin.core.model

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Every id the app creates is a UUIDv7 (time-ordered), the same as the backup server. */
object Ids {
    /** A new UUIDv7, lowercase with dashes. */
    @OptIn(ExperimentalUuidApi::class)
    fun newId(): String = Uuid.generateV7().toString()

    /** 12 hex characters from the random tail of a new UUIDv7, for revision suffixes in file names. */
    fun newShortKey(): String = newId().replace("-", "").takeLast(SHORT_KEY_LENGTH)

    fun isUuidV7(id: String): Boolean = UUID_V7.matches(id)

    private const val SHORT_KEY_LENGTH = 12
    private val UUID_V7 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
}
