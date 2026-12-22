package com.quillandcell.bitden.data.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.quillandcell.bitden.covers.CoverRepository
import com.quillandcell.bitden.data.db.DenDatabase
import com.quillandcell.bitden.data.db.FolderWithCount
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.data.db.RomFolderEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** What the scanner is doing, for the library's progress bar and messages. */
data class ScanStatus(
    val running: Boolean = false,
    val folderName: String? = null,
    val filesChecked: Int = 0,
    /** Folders that couldn't be read on the last scan (permission lost, SD card removed ...). */
    val unreachableFolders: List<String> = emptyList(),
    val lastSummary: String? = null,
    /**
     * After a scan that read every folder: files for the other Den apps (package -> count).
     * Null while scanning, or when a folder couldn't be read (counts would be partial).
     */
    val otherConsoles: Map<String, Int>? = null,
)

/**
 * The game library: folders the user granted (SAF), the games found in them, and single files
 * opened on their own. The UI observes the Flows; every write goes through here.
 */
class LibraryRepository(
    private val context: Context,
    private val db: DenDatabase,
    private val scope: CoroutineScope,
    private val covers: CoverRepository,
) {
    private val resolver = context.contentResolver
    private val scanner = LibraryScanner(RoomLibraryStore(db))
    private val scanMutex = Mutex()

    val games: Flow<List<GameEntity>> = db.games().observeAll()
    val recent: Flow<List<GameEntity>> = db.games().observeRecent(12)
    val folders: Flow<List<FolderWithCount>> = db.romFolders().observeWithCounts()

    private val _scanStatus = MutableStateFlow(ScanStatus())
    val scanStatus: StateFlow<ScanStatus> = _scanStatus.asStateFlow()

    // ---------------------------------------------------------------- folders -------------

    /** Keeps read access to a folder from the system folder picker, then scans it. */
    suspend fun addFolder(treeUri: Uri) {
        withContext(Dispatchers.IO) {
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val name = DocumentFile.fromTreeUri(context, treeUri)?.name ?: "Games"
            val existing = db.romFolders().findByTreeUri(treeUri.toString())
            if (existing == null) {
                db.romFolders().insert(RomFolderEntity(treeUri = treeUri.toString(), displayName = name, addedAt = System.currentTimeMillis()))
            }
        }
        rescanAll()
    }

    /** Forgets a folder: its games leave the library (battery saves stay on the device). */
    suspend fun removeFolder(folder: RomFolderEntity) = withContext(Dispatchers.IO) {
        db.romFolders().delete(folder)
        runCatching { resolver.releasePersistableUriPermission(Uri.parse(folder.treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        Unit
    }

    /** Rescans every folder (app start, pull-to-refresh, after adding a folder). */
    fun rescanAll() {
        scope.launch {
            scanMutex.withLock {
                val folders = db.romFolders().all()
                val unreachable = mutableListOf<String>()
                var added = 0
                var removed = 0
                val otherConsoles = mutableMapOf<String, Int>()
                for (folder in folders) {
                    _scanStatus.update { it.copy(running = true, folderName = folder.displayName, filesChecked = 0) }
                    try {
                        val result = withContext(Dispatchers.IO) {
                            scanner.scanFolder(folder.id, SafDocumentTree(resolver, Uri.parse(folder.treeUri))) { n ->
                                if (n % 25 == 0) _scanStatus.update { it.copy(filesChecked = n) }
                            }
                        }
                        // Same-named images beside the games (or in a "covers" folder): local cover art.
                        runCatching { // a bad picture must never break the scan
                            val inFolder = db.games().inFolder(folder.id)
                            val byUri = inFolder.associateBy { it.documentUri }
                            covers.syncLocalCovers(
                                found = result.localCovers.mapNotNull { (uri, img) -> byUri[uri]?.let { it.id to img } }.toMap(),
                                folderGameIds = inFolder.map { it.id },
                                complete = result.complete,
                            )
                        }
                        added += result.added
                        removed += result.removed
                        result.otherConsoles.forEach { (pkg, n) -> otherConsoles.merge(pkg, n, Int::plus) }
                        if (!result.complete) unreachable += folder.displayName
                    } catch (e: IOException) {
                        unreachable += folder.displayName
                    } catch (e: IllegalArgumentException) { // malformed / stale tree URI
                        unreachable += folder.displayName
                    }
                }
                val summary = buildList {
                    if (added > 0) add("$added new game${if (added == 1) "" else "s"}")
                    if (removed > 0) add("$removed removed")
                }.joinToString(", ").ifEmpty { null }
                _scanStatus.value = ScanStatus(
                    running = false, unreachableFolders = unreachable, lastSummary = summary,
                    otherConsoles = if (unreachable.isEmpty()) otherConsoles else null,
                )
                // Box art for new games (only if the player said yes; Wi-Fi / unmetered only).
                covers.downloadMissing(manual = false)
            }
        }
    }

    fun clearScanSummary() = _scanStatus.update { it.copy(lastSummary = null) }

    // ---------------------------------------------------------------- single files --------

    /**
     * Adds one game file picked with the system file picker (no folder), keeping access to it.
     * @throws IOException if it isn't a SNES game or can't be read.
     */
    suspend fun addSingleFile(uri: Uri): GameEntity = withContext(Dispatchers.IO) {
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        db.games().findByUri(uri.toString())?.let { return@withContext it }

        var name = "game.sfc"
        var size = 0L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0) ?: name
                size = if (c.isNull(1)) 0 else c.getLong(1)
            }
        }
        val modified = DocumentFile.fromSingleUri(context, uri)?.lastModified() ?: 0L
        val entry = DocEntry(uri.toString(), name, isDirectory = false, size = size, lastModified = modified)
        val game = scanner.identifySingleFile(entry) {
            resolver.openInputStream(uri) ?: throw IOException("Couldn't open $name")
        } ?: throw IOException("$name isn't a supported game (.sfc, .smc, .fig, .swc, or a .zip or .7z containing one)")
        val id = db.games().upsertBlocking(game)
        covers.downloadMissing(manual = false)
        game.copy(id = id)
    }

    // ---------------------------------------------------------------- per game ------------

    suspend fun setFavorite(gameId: Long, favorite: Boolean) = db.games().setFavorite(gameId, favorite)

    /** Puts the game at the front of "Continue playing" right away. */
    suspend fun markPlayed(gameId: Long) = db.games().recordPlay(gameId, System.currentTimeMillis(), 0)

    suspend fun addPlayTime(gameId: Long, seconds: Long) {
        if (seconds > 0) db.games().recordPlay(gameId, System.currentTimeMillis(), seconds)
    }

    suspend fun game(id: Long): GameEntity? = db.games().get(id)
}
