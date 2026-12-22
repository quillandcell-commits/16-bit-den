package com.quillandcell.bitden.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.bitden.DenApplication
import com.quillandcell.bitden.data.db.FolderWithCount
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.data.db.RomFolderEntity
import com.quillandcell.bitden.data.library.ScanStatus
import com.quillandcell.bitden.settings.ProFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import com.quillandcell.bitden.BuildConfig
import com.quillandcell.bitden.family.DenApp
import com.quillandcell.bitden.family.DenFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryFilter { ALL, FAVORITES }

/** Library sort orders (remembered). */
enum class LibrarySort(val label: String) {
    TITLE("A–Z"),
    RECENTLY_PLAYED("Recently played"),
    MOST_PLAYED("Most played"),
    RECENTLY_ADDED("Recently added");

    fun apply(games: List<GameEntity>): List<GameEntity> = when (this) {
        TITLE -> games.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayTitle })
        RECENTLY_PLAYED -> games.sortedWith(
            compareByDescending<GameEntity> { it.lastPlayedAt ?: Long.MIN_VALUE }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayTitle },
        )
        MOST_PLAYED -> games.sortedWith(
            compareByDescending<GameEntity> { it.playTimeSeconds }
                .thenByDescending { it.lastPlayedAt ?: Long.MIN_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayTitle },
        )
        RECENTLY_ADDED -> games.sortedWith(
            compareByDescending<GameEntity> { it.addedAt }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.displayTitle },
        )
    }

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: TITLE
    }
}

/** Grid of cover tiles, or a list with small covers (remembered). */
enum class LibraryView { GRID, LIST }

/** Search box, filter, sort and view: everything the player chose about how the library looks. */
private data class LibraryControls(val query: String, val filter: LibraryFilter, val sort: LibrarySort, val view: LibraryView)

data class LibraryUiState(
    val loading: Boolean = true,
    val games: List<GameEntity> = emptyList(),
    /** Every game, ignoring the library's search and Favorites filter (home screen pickers). */
    val allGames: List<GameEntity> = emptyList(),
    val recent: List<GameEntity> = emptyList(),
    val totalGames: Int = 0,
    val folders: List<FolderWithCount> = emptyList(),
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySort = LibrarySort.TITLE,
    val view: LibraryView = LibraryView.GRID,
    val scan: ScanStatus = ScanStatus(),
) {
    val hasFolders get() = folders.isNotEmpty()
    val showRecent get() = recent.isNotEmpty() && query.isBlank() && filter == LibraryFilter.ALL
}

/** Unidirectional data flow for the library: one immutable [state], intent functions below. */
class LibraryViewModel(private val app: DenApplication) : ViewModel() {
    private val library = app.library

    // ---- Den family: "we found games for a sister app" notes on the home screen ----
    private val _familyFinds = MutableStateFlow(visibleFinds())
    /** Sister apps with games waiting in the player's folders, most games first. */
    val familyFinds: StateFlow<List<Pair<DenApp, Int>>> = _familyFinds.asStateFlow()

    init {
        viewModelScope.launch {
            library.scanStatus.collect { status ->
                val found = status.otherConsoles ?: return@collect // only complete scans count
                app.globalSettings.familyFound = DenFamily.encodeCounts(found)
                _familyFinds.value = visibleFinds()
            }
        }
    }

    fun dismissFamilyFind(app: DenApp) {
        this.app.globalSettings.familyDismissed = this.app.globalSettings.familyDismissed + app.packageName
        _familyFinds.value = visibleFinds()
    }

    private fun visibleFinds(): List<Pair<DenApp, Int>> {
        val settings = app.globalSettings
        return DenFamily.decodeCounts(settings.familyFound)
            .filterKeys { it !in settings.familyDismissed }
            .mapNotNull { (pkg, count) ->
                DenFamily.byPackage(pkg)?.takeIf { it.listed || BuildConfig.DEBUG }?.let { it to count }
            }
            .sortedByDescending { it.second }
    }
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(LibraryFilter.ALL)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val sort = MutableStateFlow(LibrarySort.of(app.globalSettings.librarySort))
    private val view = MutableStateFlow(if (app.globalSettings.libraryView == LibraryView.LIST.name) LibraryView.LIST else LibraryView.GRID)

    private val controls = combine(query, filter, sort, view) { q, f, s, v -> LibraryControls(q, f, s, v) }

    val state: StateFlow<LibraryUiState> = combine(
        library.games, library.recent, library.folders, library.scanStatus, controls,
    ) { games, recent, folders, scan, c ->
        val q = c.query
        val f = c.filter
        val needle = q.trim()
        val shown = c.sort.apply(games)
            .filter { f == LibraryFilter.ALL || it.isFavorite }
            .filter {
                needle.isEmpty() ||
                    it.displayTitle.contains(needle, ignoreCase = true) ||
                    it.fileName.contains(needle, ignoreCase = true) ||
                    (it.headerTitle?.contains(needle, ignoreCase = true) ?: false)
            }
        LibraryUiState(
            loading = false, games = shown, allGames = games, recent = recent, totalGames = games.size,
            folders = folders, query = q, filter = f, sort = c.sort, view = c.view, scan = scan,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun setQuery(text: String) { query.value = text }
    fun setFilter(f: LibraryFilter) { filter.value = f }
    fun setSort(s: LibrarySort) { sort.value = s; app.globalSettings.librarySort = s.name }
    fun setView(v: LibraryView) { view.value = v; app.globalSettings.libraryView = v.name }

    // ---- cover art ----

    private val covers = app.covers
    val coverPromptOpen: StateFlow<Boolean> = covers.promptOpen
    val coverDownloadOn: StateFlow<Boolean> = covers.enabled
    val coverProgress = covers.progress

    private val _coverSettingsOpen = MutableStateFlow(false)
    val coverSettingsOpen: StateFlow<Boolean> = _coverSettingsOpen.asStateFlow()
    fun openCoverSettings() { _coverSettingsOpen.value = true }
    fun closeCoverSettings() { _coverSettingsOpen.value = false }

    fun answerCoverPrompt(download: Boolean) = covers.answerPrompt(download)
    fun setCoverDownload(on: Boolean) = covers.setEnabled(on)
    fun refreshCovers() {
        covers.downloadMissing(manual = true)
        _message.value = "Looking for cover art…"
    }
    suspend fun coverCacheBytes(): Long = covers.cacheBytes()
    fun clearCoverCache() = viewModelScope.launch {
        covers.clearCache()
        _message.value = "Cover cache cleared"
        library.rescanAll() // copies same-named local images again (downloads only if switched on)
    }

    fun setCover(game: GameEntity, source: Uri) = viewModelScope.launch {
        runCatching { covers.setUserCover(game, source) }
            .onSuccess { _message.value = "New cover for ${game.displayTitle}" }
            .onFailure { _message.value = "Couldn't use that picture: ${it.message}" }
    }

    fun addFolder(treeUri: Uri) = viewModelScope.launch {
        runCatching { library.addFolder(treeUri) }
            .onFailure { _message.value = "Couldn't add that folder: ${it.message}" }
    }

    fun removeFolder(folder: RomFolderEntity) = viewModelScope.launch { library.removeFolder(folder) }

    fun rescan() = library.rescanAll()

    fun toggleFavorite(game: GameEntity) = viewModelScope.launch { library.setFavorite(game.id, !game.isFavorite) }

    // ---- battery saves & covers (details sheet / menu) ----

    fun hasBatterySave(game: GameEntity) = app.saveFiles.hasSrm(app.saveNameFor(game))

    suspend fun hasAutoSave(game: GameEntity) = app.saveStates.hasAutoSave(app.saveNameFor(game))

    /** The auto-save's thumbnail: the picture of where the player left off (home screen). */
    suspend fun resumePicture(game: GameEntity): java.io.File? =
        withContext(Dispatchers.IO) { app.saveStates.autoThumbnail(app.saveNameFor(game)) }

    // ---- patches (fan translations / ROM hacks) ----

    fun patchName(game: GameEntity): String? = app.patches.active(game.id)?.name

    fun setPatch(game: GameEntity, source: Uri) = viewModelScope.launch {
        runCatching { app.patches.set(game.id, source) }
            .onSuccess { _message.value = "Patch added: ${game.displayTitle} now plays with ${it.name} (with its own saves)" }
            .onFailure { _message.value = "Couldn't add the patch: ${it.message}" }
        patchVersion.value++
    }

    fun removePatch(game: GameEntity) {
        app.patches.remove(game.id)
        _message.value = "Patch removed: ${game.displayTitle} plays the original again"
        patchVersion.value++
    }

    /** Bumped when a patch changes, so the details sheet re-reads it. */
    val patchVersion = MutableStateFlow(0)

    val canExportSaves: Boolean get() = app.entitlements.has(ProFeature.SAVE_EXPORT)

    fun exportSrm(game: GameEntity, target: Uri) = viewModelScope.launch {
        val name = app.saveNameFor(game)
        runCatching { app.saveFiles.exportSrm(name, target) }
            .onSuccess { _message.value = "Exported $name.srm" }
            .onFailure { _message.value = "Export failed: ${it.message}" }
    }

    fun importSrm(game: GameEntity, source: Uri) = viewModelScope.launch {
        val name = app.saveNameFor(game)
        if (app.session.isRunning(name)) {
            _message.value = "Quit ${game.displayTitle} first, then import its save"
            return@launch
        }
        runCatching { app.saveFiles.importSrm(name, source) }
            .onSuccess { _message.value = "Battery save imported (the old one was kept as .srm.bak)" }
            .onFailure { _message.value = "Import failed: ${it.message}" }
    }

    fun backupAllSaves(target: Uri) = viewModelScope.launch {
        runCatching { app.saveFiles.backupAll(target) }
            .onSuccess { n -> _message.value = "Backed up $n battery save${if (n == 1) "" else "s"}" }
            .onFailure { _message.value = "Backup failed: ${it.message}" }
    }

    // ---- save-sync folder ----

    private val _syncFolder = MutableStateFlow<String?>(null)
    /** Name of the sync folder, or null when saves aren't synced. */
    val syncFolder: StateFlow<String?> = _syncFolder.asStateFlow()

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { _syncFolder.value = app.saveSync.folderName() }
    }

    fun setSyncFolder(tree: Uri) = viewModelScope.launch {
        runCatching { app.saveSync.setFolder(tree) }
            .onSuccess { r ->
                _syncFolder.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.saveSync.folderName() }
                _message.value = "Syncing saves with ${_syncFolder.value ?: "that folder"}: ${summary(r)}"
            }
            .onFailure { _message.value = "Couldn't use that folder: ${it.message}" }
    }

    fun syncNow() = viewModelScope.launch {
        runCatching { app.saveSync.syncAll() }
            .onSuccess { _message.value = "Saves synced: ${summary(it)}" }
            .onFailure { _message.value = "Sync failed: ${it.message}" }
    }

    fun stopSync() {
        app.saveSync.clearFolder()
        _syncFolder.value = null
        _message.value = "Saves are no longer synced (nothing was deleted)"
    }

    private fun summary(r: com.quillandcell.bitden.saves.SaveSync.Result) = when {
        r.pulled == 0 && r.pushed == 0 -> "everything was already up to date"
        else -> "${r.pushed} copied to the folder, ${r.pulled} newer one${if (r.pulled == 1) "" else "s"} taken from it"
    }

    /** "Reset cover": forgets the player's own cover; the automatic one (or the placeholder) is back. */
    fun clearCover(game: GameEntity) = viewModelScope.launch { covers.resetUserCover(game) }

    fun consumeScanSummary() = library.clearScanSummary()
    fun dismissMessage() { _message.value = null }
}
