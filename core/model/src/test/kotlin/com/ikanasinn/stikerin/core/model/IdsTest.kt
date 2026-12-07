package com.ikanasinn.stikerin.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IdsTest {
    @Test
    fun newId_isLowercaseUuidV7() {
        val id = Ids.newId()

        assertThat(Ids.isUuidV7(id)).isTrue()
        assertThat(java.util.UUID.fromString(id).version()).isEqualTo(7)
    }

    @Test
    fun newIds_areUniqueAndTimeOrdered() {
        val ids = List(1000) { Ids.newId() }

        assertThat(ids.toSet()).hasSize(ids.size)
        assertThat(ids).isInStrictOrder()
    }

    @Test
    fun isUuidV7_rejectsOtherVersionsAndFormats() {
        assertThat(Ids.isUuidV7("3f2b8c1e-4d5a-4b6c-8d7e-9f0a1b2c3d4e")).isFalse()
        assertThat(Ids.isUuidV7("0193A1B2-C3D4-7E5F-8A9B-0C1D2E3F4A5B")).isFalse()
        assertThat(Ids.isUuidV7("0193a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b")).isTrue()
        assertThat(Ids.isUuidV7("not-an-id")).isFalse()
    }

    @Test
    fun newShortKey_isTwelveHexCharacters() {
        val keys = List(100) { Ids.newShortKey() }

        keys.forEach { assertThat(it).matches("[0-9a-f]{12}") }
        assertThat(keys.toSet()).hasSize(keys.size)
    }
}
