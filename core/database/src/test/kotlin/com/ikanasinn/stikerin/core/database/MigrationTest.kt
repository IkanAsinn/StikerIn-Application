package com.ikanasinn.stikerin.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        StikerinDatabase::class.java,
    )

    @Test
    fun migrate1To2_keepsPacksAndAddsNullTraySticker() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO packs (id, name, author, is_animated, tray_icon_path, version, created_at, updated_at) " +
                    "VALUES ('p1', 'Kucing', 'Ana', 0, '/t.png', 3, 1, 2)",
            )
        }

        helper.runMigrationsAndValidate(DB, 2, true).use { db ->
            db.query("SELECT name, version, tray_icon_path, tray_sticker_id FROM packs WHERE id = 'p1'").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getString(0)).isEqualTo("Kucing")
                assertThat(c.getInt(1)).isEqualTo(3)
                assertThat(c.getString(2)).isEqualTo("/t.png")
                assertThat(c.isNull(3)).isTrue()
            }
        }
    }

    private companion object {
        const val DB = "migration-test"
    }
}
