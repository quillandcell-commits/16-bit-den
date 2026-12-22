package com.quillandcell.bitden.data.library

import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.family.DenFamily
import com.quillandcell.bitden.family.ThisDen
import com.quillandcell.bitden.rom.RomFormats
import com.quillandcell.bitden.rom.RomPayload
import com.quillandcell.bitden.rom.RomReader
import com.quillandcell.bitden.rom.SaveNames
import java.io.IOException
import java.io.InputStream

/** One file or folder inside a user-granted folder. */
data class DocEntry(
    val uri: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
)

/** A folder tree the scanner can walk. On Android: SafDocumentTree. In tests: a fake. */
interface DocumentTree {
    val rootUri: String

    /** @throws IOException if the folder can't be listed (permission lost, SD card removed ...) */
    fun listChildren(dirUri: String): List<DocEntry>

    fun open(fileUri: String): InputStream
}

/** What the scanner needs from the database. Blocking calls: always run off the main thread. */
interface LibraryStore {
    fun gamesInFolder(folderId: Long): List<GameEntity>
    /** CRC of the game that already uses [saveName], or null if nobody does. */
    fun crcOwningSaveName(saveName: String): Long?
    /** A game the user opened on its own (no folder) with this CRC, if any. */
    fun singleFileGameWithCrc(crc32: Long): GameEntity?
    fun upsert(game: GameEntity): Long
    fun delete(ids: List<Long>)
    fun markScanned(folderId: Long, time: Long)
}

data class ScanResult(
    val found: Int = 0,
    val added: Int = 0,
    val updated: Int = 0,
    val moved: Int = 0,
    /** Games first opened as single files, now found in this folder (no duplicate entry). */
    val adopted: Int = 0,
    val removed: Int = 0,
    val notGames: Int = 0,
    /** False if part of the tree couldn't be listed; then nothing was removed. */
    val complete: Boolean = true,
    val unreadable: List<String> = emptyList(),
    /** Files for the other Den apps (package -> count), e.g. .gba files: Cartridge Den. */
    val otherConsoles: Map<String, Int> = emptyMap(),
    /** Game file URI -> same-named image beside it or in a "covers" folder (local cover art). */
    val localCovers: Map<String, DocEntry> = emptyMap(),
)

/**
 * Matches game files to same-named images: "Bramble Run.sfc" gets "Bramble Run.png" from the
 * same folder, else from a "covers" folder inside that folder, else from any "covers" folder in
 * the tree. .png, .jpg, .jpeg and .webp; names compare without case.
 */
object LocalCoverMatcher {
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    const val COVERS_FOLDER = "covers"

    fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

    fun stem(name: String) = (if ('.' in name) name.substringBeforeLast('.') else name).lowercase()

    /**
     * @param roms game files with the URI of the folder each is in
     * @param images image files with the URI of the folder each is in
     * @param coversFolders URI of each folder named "covers" -> URI of the folder it is in
     */
    fun match(
        roms: List<Pair<DocEntry, String>>,
        images: List<Pair<DocEntry, String>>,
        coversFolders: Map<String, String>,
    ): Map<String, DocEntry> {
        if (images.isEmpty()) return emptyMap()
        val byDirAndStem = HashMap<Pair<String, String>, DocEntry>()
        val inAnyCovers = HashMap<String, DocEntry>()
        for ((img, dir) in images) {
            val key = stem(img.name)
            byDirAndStem.putIfAbsent(dir to key, img)
            if (dir in coversFolders) inAnyCovers.putIfAbsent(key, img)
        }
        val coversIn = HashMap<String, MutableList<String>>() // parent folder -> its "covers" folders
        coversFolders.forEach { (covers, parent) -> coversIn.getOrPut(parent) { mutableListOf() } += covers }
        val out = HashMap<String, DocEntry>()
        for ((rom, dir) in roms) {
            val key = stem(rom.name)
            val img = byDirAndStem[dir to key]
                ?: coversIn[dir]?.firstNotNullOfOrNull { byDirAndStem[it to key] }
                ?: inAnyCovers[key]
            if (img != null) out[rom.uri] = img
        }
        return out
    }
}

/**
 * Finds SNES games (.sfc, .smc, .fig, .swc, .zip, .7z) in a folder tree and keeps the library in step with it.
 *
 *  * Fast rescans: files whose size and date haven't changed are not opened again.
 *  * Renamed / moved files keep their library entry (favorite, play time, save) by CRC match.
 *  * Removed files leave the library, but only after a complete listing: if the SD card is
 *    out or permission was lost, nothing is deleted.
 */
class LibraryScanner(
    private val store: LibraryStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val MAX_DEPTH = 8
        const val MAX_FILES = 20_000

        /** "Chrono Trigger (USA) [!].sfc" -> "Chrono Trigger". Falls back to the full name. */
        fun displayTitleOf(fileName: String): String {
            val stem = fileName.substringBeforeLast('.')
            val cleaned = stem.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").replace('_', ' ').trim()
            return cleaned.ifEmpty { stem }
        }
    }

    /** @throws IOException if the folder itself can't be listed (nothing is changed then). */
    fun scanFolder(folderId: Long, tree: DocumentTree, onProgress: (Int) -> Unit = {}): ScanResult {
        val otherConsoles = mutableMapOf<String, Int>()
        val walked = walk(tree, otherConsoles)
        val files = walked.files
        val complete = walked.complete
        val existing = store.gamesInFolder(folderId)
        val byUri = existing.associateBy { it.documentUri }
        val walkedUris = files.mapTo(HashSet()) { it.uri }
        // Library entries whose file wasn't found: maybe renamed/moved (matched by CRC below).
        val orphans = existing.filter { it.documentUri !in walkedUris }.toMutableList()
        val noLongerGames = mutableListOf<Long>()
        val unreadable = mutableListOf<String>()
        var added = 0
        var updated = 0
        var moved = 0
        var adopted = 0
        var notGames = 0

        files.forEachIndexed { index, file ->
            onProgress(index + 1)
            val old = byUri[file.uri]
            if (old != null && old.fileSize == file.size && old.fileLastModified == file.lastModified) return@forEachIndexed

            val payload = try {
                tree.open(file.uri).use { RomReader.read(it, file.name) }
            } catch (e: IOException) {
                unreadable += file.name
                return@forEachIndexed
            }
            val header = payload?.header
            if (payload == null || header == null) {
                notGames++
                if (old != null) noLongerGames += old.id
                return@forEachIndexed
            }

            when {
                old != null -> {
                    store.upsert(old.withFileInfo(file, payload))
                    updated++
                }
                else -> {
                    val movedFrom = orphans.firstOrNull { it.crc32 == header.crc32 }
                    if (movedFrom != null) {
                        orphans.remove(movedFrom)
                        store.upsert(movedFrom.withFileInfo(file, payload).copy(documentUri = file.uri))
                        moved++
                    } else {
                        val single = store.singleFileGameWithCrc(header.crc32)
                        if (single != null) {
                            // Opened on its own earlier: move it into this folder, keeping its
                            // favorite, play time and save, instead of listing it twice.
                            store.upsert(single.withFileInfo(file, payload).copy(folderId = folderId, documentUri = file.uri))
                            adopted++
                        } else {
                            store.upsert(newGame(folderId, file, payload))
                            added++
                        }
                    }
                }
            }
        }

        val toRemove = if (complete) orphans.map { it.id } + noLongerGames else emptyList()
        if (toRemove.isNotEmpty()) store.delete(toRemove)
        store.markScanned(folderId, clock())
        return ScanResult(
            found = files.size, added = added, updated = updated, moved = moved, adopted = adopted,
            removed = toRemove.size, notGames = notGames, complete = complete, unreadable = unreadable,
            otherConsoles = otherConsoles, localCovers = walked.localCovers,
        )
    }

    /** Builds the library entry for a game opened on its own (no folder). Null if not a game. */
    fun identifySingleFile(file: DocEntry, open: () -> InputStream): GameEntity? {
        val payload = open().use { RomReader.read(it, file.name) } ?: return null
        if (payload.header == null) return null
        return newGame(folderId = null, file = file, payload = payload)
    }

    /** Counts a file another Den app plays (by extension only: nothing is opened). */
    private fun countSibling(name: String, into: MutableMap<String, Int>) {
        DenFamily.siblingFor(name, ThisDen.PACKAGE)?.let { into.merge(it.packageName, 1, Int::plus) }
    }

    /** What one walk of a folder tree found. */
    private class Walk(
        val files: List<DocEntry>,
        val complete: Boolean,
        val localCovers: Map<String, DocEntry>,
    )

    private fun walk(tree: DocumentTree, otherConsoles: MutableMap<String, Int>): Walk {
        val files = mutableListOf<DocEntry>()
        val romDirs = mutableListOf<Pair<DocEntry, String>>()
        val images = mutableListOf<Pair<DocEntry, String>>()
        val coversFolders = HashMap<String, String>()
        var complete = true
        val stack = ArrayDeque<Pair<String, Int>>()

        fun take(child: DocEntry, dir: String, depth: Int) {
            if (child.name.startsWith(".")) return
            when {
                child.isDirectory -> {
                    if (child.name.equals(LocalCoverMatcher.COVERS_FOLDER, ignoreCase = true)) coversFolders[child.uri] = dir
                    if (depth < MAX_DEPTH) stack.addLast(child.uri to depth + 1)
                }
                RomFormats.isSupported(child.name) -> {
                    files += child
                    romDirs += child to dir
                }
                LocalCoverMatcher.isImage(child.name) -> images += child to dir
                else -> countSibling(child.name, otherConsoles)
            }
        }

        // Root failure propagates: abort the scan.
        tree.listChildren(tree.rootUri).forEach { take(it, tree.rootUri, 0) }
        while (stack.isNotEmpty() && files.size < MAX_FILES) {
            val (dir, depth) = stack.removeLast()
            val children = try {
                tree.listChildren(dir)
            } catch (e: IOException) {
                complete = false
                continue
            }
            for (child in children) take(child, dir, depth)
        }
        if (files.size >= MAX_FILES) complete = false
        val kept = files.take(MAX_FILES)
        return Walk(kept, complete, LocalCoverMatcher.match(romDirs.take(MAX_FILES), images, coversFolders))
    }

    private fun newGame(folderId: Long?, file: DocEntry, payload: RomPayload): GameEntity {
        val header = payload.header!!
        return GameEntity(
            folderId = folderId,
            documentUri = file.uri,
            fileName = file.name,
            displayTitle = displayTitleOf(file.name),
            headerTitle = header.title.ifBlank { null },
            region = header.region.name,
            mapMode = header.mapMode.name,
            chip = header.chip.name,
            romSizeBytes = payload.bytes.size,
            sramSizeBytes = header.sramSizeBytes,
            crc32 = header.crc32,
            saveName = SaveNames.choose(file.name, header.crc32) { store.crcOwningSaveName(it) },
            fileSize = file.size,
            fileLastModified = file.lastModified,
            addedAt = clock(),
        )
    }

    /** Refreshes file-derived fields, keeping id, favorite, play time and the save name. */
    private fun GameEntity.withFileInfo(file: DocEntry, payload: RomPayload): GameEntity {
        val header = payload.header!!
        return copy(
            fileName = file.name,
            displayTitle = displayTitleOf(file.name),
            headerTitle = header.title.ifBlank { null },
            region = header.region.name,
            mapMode = header.mapMode.name,
            chip = header.chip.name,
            romSizeBytes = payload.bytes.size,
            sramSizeBytes = header.sramSizeBytes,
            crc32 = header.crc32,
            fileSize = file.size,
            fileLastModified = file.lastModified,
        )
    }
}
