package com.quillandcell.bitden.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.bitden.data.db.DenDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every schema change must keep existing players' libraries. This builds a real v1 database
 * (from app/schemas/.../1.json), migrates it and checks the result against 2.json.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), DenDatabase::class.java)

    @Test
    fun v1ToV2KeepsLibraryAndAddsNewSettingColumns() {
        helper.createDatabase(dbName, 1).apply {
            execSQL("INSERT INTO rom_folders (id, tree_uri, display_name, added_at) VALUES (1, 'content://tree/roms', 'ROMs', 0)")
            execSQL(
                """INSERT INTO games (id, folder_id, document_uri, file_name, display_title, rom_size_bytes,
                   sram_size_bytes, crc32, save_name, file_size, file_last_modified, added_at, play_time_seconds, is_favorite)
                   VALUES (5, 1, 'content://doc/a', 'Quest.sfc', 'Quest', 1048576, 8192, 305419896, 'Quest', 1048576, 1, 1, 3600, 1)""",
            )
            execSQL("INSERT INTO game_settings (game_id, aspect_mode, integer_scale, shader) VALUES (5, 'CRT_4_3', 0, 'CRT_SCANLINES')")
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 2, true)

        db.query("SELECT display_title, play_time_seconds, is_favorite, save_name FROM games WHERE id = 5").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Quest", c.getString(0))
            assertEquals(3600L, c.getLong(1))
            assertEquals(1, c.getInt(2))
            assertEquals("Quest", c.getString(3))
        }
        db.query("SELECT aspect_mode, shader, crop_overscan, run_ahead FROM game_settings WHERE game_id = 5").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("CRT_4_3", c.getString(0))
            assertEquals("CRT_SCANLINES", c.getString(1))
            assertTrue("new columns start empty (= follow global)", c.isNull(2) && c.isNull(3))
        }
        db.close()
    }
}
