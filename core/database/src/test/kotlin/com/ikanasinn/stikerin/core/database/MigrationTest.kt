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

    @Test
    fun migrate2To3_keepsPacksAsNeverSyncedWithTheirOwnWhatsAppIdAndAddsSyncTables() {
        helper.createDatabase(DB, 2).use { db ->
            db.execSQL(
                "INSERT INTO packs (id, name, author, is_animated, tray_icon_path, version, created_at, updated_at, tray_sticker_id) " +
                    "VALUES ('p1', 'Kucing', 'Ana', 0, NULL, 5, 1, 2, NULL)",
            )
        }

        helper.runMigrationsAndValidate(DB, 3, true).use { db ->
            db.query("SELECT version, synced_version, remote_version, whatsapp_identifier FROM packs WHERE id = 'p1'").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getInt(0)).isEqualTo(5)
                assertThat(c.isNull(1)).isTrue()
                assertThat(c.isNull(2)).isTrue()
                assertThat(c.isNull(3)).isTrue()
            }
            db.query("SELECT COUNT(*) FROM sync_files").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getInt(0)).isEqualTo(0)
            }
            db.query("SELECT COUNT(*) FROM sync_deleted_packs").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getInt(0)).isEqualTo(0)
            }
        }
    }

    @Test
    fun migrate3To4_turnsAutoFitOnForExistingStickers() {
        helper.createDatabase(DB, 3).use { db ->
            db.execSQL(
                "INSERT INTO packs (id, name, author, is_animated, tray_icon_path, version, created_at, updated_at, tray_sticker_id) " +
                    "VALUES ('p1', 'Kucing', 'Ana', 0, NULL, 5, 1, 2, NULL)",
            )
            db.execSQL(
                "INSERT INTO stickers (id, pack_id, sort_order, source_json, mask_path, keep_background, layers_json, " +
                    "emojis_json, effect_json, rendered_path, created_at) " +
                    "VALUES ('s1', 'p1', 0, '{}', NULL, 1, '[]', '[]', NULL, '/s1.webp', 3)",
            )
        }

        helper.runMigrationsAndValidate(DB, 4, true).use { db ->
            db.query("SELECT auto_fit, rendered_path, keep_background FROM stickers WHERE id = 's1'").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getInt(0)).isEqualTo(1)
                assertThat(c.getString(1)).isEqualTo("/s1.webp")
                assertThat(c.getInt(2)).isEqualTo(1)
            }
        }
    }

    private companion object {
        const val DB = "migration-test"
    }
}
