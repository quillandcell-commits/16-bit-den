package com.quillandcell.bitden.data.library

import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.rom.RomReader
import com.quillandcell.bitden.rom.SaveNames
import com.quillandcell.bitden.rom.SnesHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** JVM tests for the library scanner, with an in-memory folder tree and database. */
class LibraryScannerTest {

    // ---------------------------------------------------------------- test fixtures -------
    private val baseRom = File("src/main/assets/testrom/den_test_pattern.sfc").readBytes()

    /** A distinct valid "game": the test ROM with one unused byte changed (new CRC). */
    private fun rom(variant: Int): ByteArray = baseRom.copyOf().also { it[0x10000 + variant] = variant.toByte() }

    private fun zipOf(entryName: String, bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt")); zip.write("hi".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry(entryName)); zip.write(bytes); zip.closeEntry()
        }
        return out.toByteArray()
    }

    private class FakeTree : DocumentTree {
        override val rootUri = "tree:/"
        val files = sortedMapOf<String, Pair<ByteArray, Long>>() // path -> (bytes, lastModified)
        val brokenDirs = mutableSetOf<String>()
        var rootBroken = false
        val opened = mutableListOf<String>()

        fun put(path: String, bytes: ByteArray, modified: Long = 1L) { files[path] = bytes to modified }

        override fun listChildren(dirUri: String): List<DocEntry> {
            val dir = dirUri.removePrefix("tree:/")
            if (dirUri == rootUri && rootBroken) throw IOException("root gone")
            if (dir in brokenDirs) throw IOException("can't list $dir")
            val prefix = if (dir.isEmpty()) "" else "$dir/"
            val children = linkedMapOf<String, DocEntry>()
            for ((path, value) in files) {
                if (!path.startsWith(prefix)) continue
                val rest = path.removePrefix(prefix)
                val first = rest.substringBefore('/')
                if ('/' in rest) {
                    children.getOrPut(first) { DocEntry("tree:/$prefix$first", first, true, 0, 0) }
                } else {
                    children[first] = DocEntry("tree:/$path", first, false, value.first.size.toLong(), value.second)
                }
            }
            return children.values.toList()
        }

        override fun open(fileUri: String): InputStream {
            opened += fileUri
            val bytes = files[fileUri.removePrefix("tree:/")]?.first ?: throw IOException("gone")
            return ByteArrayInputStream(bytes)
        }
    }

    private class FakeStore : LibraryStore {
        val games = linkedMapOf<Long, GameEntity>()
        private var nextId = 1L
        override fun gamesInFolder(folderId: Long) = games.values.filter { it.folderId == folderId }
        override fun crcOwningSaveName(saveName: String) = games.values.firstOrNull { it.saveName == saveName }?.crc32
        override fun singleFileGameWithCrc(crc32: Long) = games.values.firstOrNull { it.folderId == null && it.crc32 == crc32 }
        override fun upsert(game: GameEntity): Long {
            val id = if (game.id == 0L) nextId++ else game.id
            games[id] = game.copy(id = id)
            return id
        }
        override fun delete(ids: List<Long>) { ids.forEach { games.remove(it) } }
        override fun markScanned(folderId: Long, time: Long) {}
        fun byName(name: String) = games.values.single { it.fileName == name }
    }

    private val tree = FakeTree()
    private val store = FakeStore()
    private val scanner = LibraryScanner(store) { 1000L }

    // ---------------------------------------------------------------- tests ---------------
    @Test
    fun findsGamesInSubfoldersAndZipsAndIgnoresOtherFiles() {
        tree.put("Chrono Quest (USA).sfc", rom(1))
        tree.put("RPGs/Mana Tale (Japan).smc", rom(2))
        tree.put("RPGs/Deep/Star Hero.zip", zipOf("inner/Star Hero.sfc", rom(3)))
        tree.put("notes.txt", "x".toByteArray())
        tree.put("Broken.sfc", ByteArray(100))                      // too small to be a game
        tree.put("Empty.zip", zipOf("nothing.txt", ByteArray(10)))  // no ROM inside
        tree.put(".hidden/Secret.sfc", rom(4))                      // hidden folders skipped

        val result = scanner.scanFolder(7, tree)

        assertEquals(5, result.found) // 3 games + Broken.sfc + Empty.zip (notes.txt / hidden skipped)
        assertEquals(3, result.added)
        assertEquals(2, result.notGames)
        assertTrue(result.complete)
        val chrono = store.byName("Chrono Quest (USA).sfc")
        assertEquals("Chrono Quest", chrono.displayTitle)
        assertEquals("Chrono Quest (USA)", chrono.saveName)
        assertEquals("DEN TEST PATTERN", chrono.headerTitle)
        assertEquals(7L, chrono.folderId)
        assertEquals("Star Hero", store.byName("Star Hero.zip").saveName)
    }

    @Test
    fun countsFilesForTheOtherDenAppsWithoutOpeningThem() {
        tree.put("Mine.sfc", rom(1))
        tree.put("Handheld/Pocket Quest.gba", ByteArray(10))
        tree.put("Handheld/Old/Tiny.GBC", ByteArray(10))
        tree.put("Discs/Big Adventure.cue", ByteArray(10))
        tree.put("Discs/Big Adventure.bin", ByteArray(10)) // ambiguous: not counted
        tree.put("Dual.nds", ByteArray(10))
        tree.put("Mixed.zip", ByteArray(10))                // archives belong to us (and aren't counted)
        tree.put(".hidden/Secret.gba", ByteArray(10))

        val result = scanner.scanFolder(1, tree)

        assertEquals(1, result.added)
        assertEquals(
            mapOf("com.quillandcell.cartridgeden" to 2, "com.quillandcell.discden" to 1, "com.quillandcell.dsden" to 1),
            result.otherConsoles,
        )
        assertTrue("sister-app files must not be opened", tree.opened.none { it.endsWith(".gba") || it.endsWith(".cue") })
    }

    @Test
    fun rescanSkipsUnchangedFilesAndKeepsUserData() {
        tree.put("A.sfc", rom(1))
        scanner.scanFolder(1, tree)
        val id = store.byName("A.sfc").id
        store.upsert(store.games.getValue(id).copy(isFavorite = true, playTimeSeconds = 99))
        tree.opened.clear()

        val again = scanner.scanFolder(1, tree)
        assertTrue("unchanged file was re-read", tree.opened.isEmpty())
        assertEquals(0, again.added + again.updated)

        tree.put("A.sfc", rom(2), modified = 2L) // file replaced
        val changed = scanner.scanFolder(1, tree)
        assertEquals(1, changed.updated)
        val game = store.games.getValue(id)
        assertTrue(game.isFavorite)
        assertEquals(99L, game.playTimeSeconds)
        assertEquals("A", game.saveName)
    }

    @Test
    fun renamedOrMovedFileKeepsItsEntryAndSave() {
        tree.put("Old Name.sfc", rom(1))
        scanner.scanFolder(1, tree)
        val before = store.byName("Old Name.sfc")
        store.upsert(before.copy(isFavorite = true))

        tree.files.remove("Old Name.sfc")
        tree.put("Sorted/New Name.sfc", rom(1))
        val result = scanner.scanFolder(1, tree)

        assertEquals(1, result.moved)
        assertEquals(0, result.removed)
        val after = store.games.values.single()
        assertEquals(before.id, after.id)
        assertEquals("tree:/Sorted/New Name.sfc", after.documentUri)
        assertEquals("Old Name", after.saveName) // save stays attached
        assertTrue(after.isFavorite)
    }

    @Test
    fun deletedFilesLeaveTheLibrary() {
        tree.put("A.sfc", rom(1))
        tree.put("B.sfc", rom(2))
        scanner.scanFolder(1, tree)
        tree.files.remove("B.sfc")
        val result = scanner.scanFolder(1, tree)
        assertEquals(1, result.removed)
        assertEquals(listOf("A.sfc"), store.games.values.map { it.fileName })
    }

    @Test
    fun partialListingNeverDeletes() {
        tree.put("A.sfc", rom(1))
        tree.put("Sub/B.sfc", rom(2))
        scanner.scanFolder(1, tree)
        tree.brokenDirs += "Sub" // e.g. permission problem inside the tree
        val result = scanner.scanFolder(1, tree)
        assertFalse(result.complete)
        assertEquals(0, result.removed)
        assertEquals(2, store.games.size)
    }

    @Test(expected = IOException::class)
    fun unreachableFolderAbortsWithoutChanges() {
        tree.put("A.sfc", rom(1))
        scanner.scanFolder(1, tree)
        tree.rootBroken = true // SD card removed / permission revoked
        try {
            scanner.scanFolder(1, tree)
        } finally {
            assertEquals(1, store.games.size)
        }
    }

    @Test
    fun saveNamesNeverCollideBetweenDifferentGames() {
        tree.put("USA/Game.sfc", rom(1))
        tree.put("Japan/Game.sfc", rom(2))  // same file name, different game
        tree.put("Backup/Game.sfc", rom(1)) // same game again: shares the save
        scanner.scanFolder(1, tree)

        val names = store.games.values.associate { it.documentUri to it.saveName }
        val crc1 = SnesHeader.parse(rom(1))!!.crc32
        val crc2 = SnesHeader.parse(rom(2))!!.crc32
        val usa = names.getValue("tree:/USA/Game.sfc")
        val japan = names.getValue("tree:/Japan/Game.sfc")
        assertEquals("same game -> same save", usa, names.getValue("tree:/Backup/Game.sfc"))
        // Whichever was found first keeps the plain name; the other game gets its CRC tag.
        assertTrue(
            "usa=$usa japan=$japan",
            (usa == "Game" && japan == SaveNames.withCrcTag("Game", crc2)) ||
                (japan == "Game" && usa == SaveNames.withCrcTag("Game", crc1)),
        )
    }

    @Test
    fun saveNameRules() {
        assertEquals("Chrono Quest (USA)", SaveNames.baseName("Chrono Quest (USA).sfc"))
        assertEquals("a_b", SaveNames.baseName("a/b.smc"))
        assertEquals("game", SaveNames.baseName(".sfc"))
        assertEquals("Game [0000ABCD]", SaveNames.withCrcTag("Game", 0xABCD))
        // Free name, same game, different game:
        assertEquals("Game", SaveNames.choose("Game.sfc", 5) { null })
        assertEquals("Game", SaveNames.choose("Game.sfc", 5) { if (it == "Game") 5L else null })
        assertEquals("Game [00000006]", SaveNames.choose("Game.sfc", 6) { if (it == "Game") 5L else null })
    }

    @Test
    fun singleFileIdentification() {
        val entry = DocEntry("doc:1", "Solo.zip", false, 1, 1)
        val game = scanner.identifySingleFile(entry) { ByteArrayInputStream(zipOf("Solo.sfc", rom(1))) }
        assertNotNull(game)
        assertNull(game!!.folderId)
        assertEquals("Solo", game.saveName)
        assertNull(scanner.identifySingleFile(DocEntry("doc:2", "x.zip", false, 1, 1)) { ByteArrayInputStream(zipOf("a.txt", ByteArray(4))) })
    }

    @Test
    fun gameOpenedOnItsOwnIsAdoptedWhenItsFolderIsAdded() {
        val single = scanner.identifySingleFile(DocEntry("doc:solo", "Solo Quest (USA).sfc", false, 1, 1)) { ByteArrayInputStream(rom(5)) }!!
        val id = store.upsert(single.copy(isFavorite = true, playTimeSeconds = 120))

        tree.put("Solo Quest (USA).sfc", rom(5))
        tree.put("Other.sfc", rom(6))
        val result = scanner.scanFolder(3, tree)

        assertEquals(1, result.adopted)
        assertEquals(1, result.added)
        assertEquals("no duplicate entry", 2, store.games.size)
        val game = store.games.getValue(id)
        assertEquals(3L, game.folderId)
        assertEquals("tree:/Solo Quest (USA).sfc", game.documentUri)
        assertEquals("Solo Quest (USA)", game.saveName)
        assertTrue(game.isFavorite)
        assertEquals(120L, game.playTimeSeconds)
    }

    @Test
    fun romReaderRejectsHugeFiles() {
        val huge = object : InputStream() { override fun read() = 0; override fun read(b: ByteArray, off: Int, len: Int) = len }
        var threw = false
        try { RomReader.read(huge, "huge.sfc") } catch (e: IOException) { threw = true }
        assertTrue(threw)
    }

    @Test
    fun displayTitles() {
        assertEquals("Super Quest", LibraryScanner.displayTitleOf("Super Quest (USA) [!].sfc"))
        assertEquals("my game", LibraryScanner.displayTitleOf("my_game.smc"))
        assertEquals("(Proto)", LibraryScanner.displayTitleOf("(Proto).sfc"))
    }
}
