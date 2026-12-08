package com.quillandcell.bitden.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.bitden.data.db.CheatEntity
import com.quillandcell.bitden.data.db.CheatFormat
import com.quillandcell.bitden.data.db.DenDatabase
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.data.db.RomFolderEntity
import com.quillandcell.bitden.data.db.SaveStateEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DenDatabaseTest {
    private lateinit var db: DenDatabase

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, DenDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    private fun game(folderId: Long?, uri: String, title: String) = GameEntity(
        folderId = folderId, documentUri = uri, fileName = "$title.sfc", displayTitle = title,
        headerTitle = title.uppercase(), region = "NORTH_AMERICA", mapMode = "LOROM", chip = "NONE",
        romSizeBytes = 0x100000, sramSizeBytes = 0x2000, crc32 = 0x1234ABCDL, saveName = title, fileSize = 0x100000,
        fileLastModified = 1L, addedAt = 1L,
    )

    @Test
    fun libraryFavoritesRecentAndCascade() = runTest {
        val folderId = db.romFolders().insert(RomFolderEntity(treeUri = "content://tree/roms", displayName = "ROMs", addedAt = 0))
        val zeta = db.games().upsert(game(folderId, "content://doc/zeta", "zeta quest"))
        val alpha = db.games().upsert(game(folderId, "content://doc/alpha", "Alpha Odyssey"))

        // Sorted case-insensitively by title
        assertEquals(listOf("Alpha Odyssey", "zeta quest"), db.games().observeAll().first().map { it.displayTitle })

        db.games().setFavorite(zeta, true)
        assertEquals(listOf(zeta), db.games().observeFavorites().first().map { it.id })

        db.games().recordPlay(alpha, time = 100, addedSeconds = 30)
        db.games().recordPlay(alpha, time = 200, addedSeconds = 15)
        val recent = db.games().observeRecent().first()
        assertEquals(listOf(alpha), recent.map { it.id })
        assertEquals(45L, recent.first().playTimeSeconds)

        db.saveStates().upsert(SaveStateEntity(gameId = alpha, slot = 1, filePath = "s1", thumbnailPath = null, createdAt = 1, sizeBytes = 10, coreVersion = "115"))
        db.cheats().upsert(CheatEntity(gameId = alpha, description = "Infinite HP", code = "C2A5-64DD", format = CheatFormat.GAME_GENIE))
        assertEquals(1, db.cheats().enabledForGame(alpha).size)

        // Scanner support queries
        assertEquals(0x1234ABCDL, db.games().crcOwningSaveNameBlocking("Alpha Odyssey"))
        assertNull(db.games().crcOwningSaveNameBlocking("Nobody"))
        assertEquals(2, db.romFolders().observeWithCounts().first().single().gameCount)
        assertEquals(2, db.games().inFolderBlocking(folderId).size)
        assertNull(db.games().singleFileWithCrcBlocking(0x1234ABCDL)) // both are in a folder
        val solo = db.games().upsert(game(null, "content://doc/solo", "Solo").copy(crc32 = 0x55L))
        assertEquals(solo, db.games().singleFileWithCrcBlocking(0x55L)?.id)

        // Removing the folder removes its games, and their states and cheats (no orphans).
        db.romFolders().delete(db.romFolders().observeAll().first().single())
        assertNull(db.games().get(alpha))
        assertTrue(db.saveStates().observeForGame(alpha).first().isEmpty())
        assertTrue(db.cheats().observeForGame(alpha).first().isEmpty())
    }
}
