package com.quillandcell.bitden.ui

import com.quillandcell.bitden.ui.emulator.GameSettingsSheet
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.bitden.BuildConfig
import com.quillandcell.bitden.DenApplication
import com.quillandcell.bitden.emu.EmulatorState
import com.quillandcell.bitden.family.DenFamily
import com.quillandcell.bitden.family.ThisDen
import com.quillandcell.bitden.ui.emulator.EmulatorScreen
import com.quillandcell.bitden.ui.home.HomeActions
import com.quillandcell.bitden.ui.home.HomeScreen
import com.quillandcell.bitden.ui.library.CoverArtPrompt
import com.quillandcell.bitden.ui.library.CoverArtSettingsDialog
import com.quillandcell.bitden.ui.library.FoldersScreen
import com.quillandcell.bitden.ui.library.LibraryActions
import com.quillandcell.bitden.ui.library.LibraryScreen
import com.quillandcell.bitden.ui.library.LibraryViewModel
import com.quillandcell.bitden.ui.licenses.LicensesScreen
import com.quillandcell.bitden.ui.pro.ProUpgradeSheet

private enum class Screen { HOME, LIBRARY, FOLDERS, LICENSES }

/**
 * App shell: home → library / folders / licenses, with the emulator shown whenever a game is
 * loaded. Folders and licenses go back to whichever screen opened them.
 * Back gestures go through BackHandler, so they take part in Android's predictive back.
 */
@Composable
fun DenApp(app: DenApplication) {
    val denVm: DenViewModel = viewModel { DenViewModel(app) }
    val libraryVm: LibraryViewModel = viewModel { LibraryViewModel(app) }
    val emuState by denVm.emulatorState.collectAsStateWithLifecycle()
    val library by libraryVm.state.collectAsStateWithLifecycle()
    val denMessage by denVm.message.collectAsStateWithLifecycle()
    val libraryMessage by libraryVm.message.collectAsStateWithLifecycle()
    val isPro by denVm.isPro.collectAsStateWithLifecycle()
    val store by denVm.store.collectAsStateWithLifecycle()
    val proSheetOpen by denVm.proSheetOpen.collectAsStateWithLifecycle()
    val patchVersion by libraryVm.patchVersion.collectAsStateWithLifecycle()
    val syncFolder by libraryVm.syncFolder.collectAsStateWithLifecycle()
    val familyFinds by libraryVm.familyFinds.collectAsStateWithLifecycle()
    val gameSettingsView by denVm.gameSettings.collectAsStateWithLifecycle()
    val ownSettingsCounts by denVm.gameSettingsCounts.collectAsStateWithLifecycle()
    val familyApps = remember { DenFamily.siblingsOf(ThisDen.PACKAGE, showUnlisted = BuildConfig.DEBUG) }
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var cameFrom by rememberSaveable { mutableStateOf(Screen.HOME) }
    fun open(next: Screen) { cameFrom = screen; screen = next }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    // System pickers: no storage permission needed, the user grants exactly what they pick.
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(libraryVm::addFolder)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(denVm::openSingleFile)
    }

    // One snackbar for every kind of message: failed launch, picker problems, scan summary.
    val failure = (emuState as? EmulatorState.Failed)?.message
    LaunchedEffect(failure, denMessage) {
        (failure ?: denMessage)?.let { snackbar.showSnackbar(it); denVm.dismissMessage() }
    }
    LaunchedEffect(libraryMessage) {
        libraryMessage?.let { snackbar.showSnackbar(it); libraryVm.dismissMessage() }
    }
    LaunchedEffect(library.scan.lastSummary) {
        library.scan.lastSummary?.let { snackbar.showSnackbar(it); libraryVm.consumeScanSummary() }
    }

    val inGame = emuState is EmulatorState.Running || emuState is EmulatorState.Loading
    when {
        inGame -> EmulatorScreen(state = emuState, vm = denVm) // Back opens its Quick Menu
        screen == Screen.FOLDERS -> {
            BackHandler { screen = cameFrom }
            FoldersScreen(
                folders = library.folders,
                scanning = library.scan.running,
                onBack = { screen = cameFrom },
                onAddFolder = { folderPicker.launchSafely(null, context, "the folder picker") },
                onRescan = libraryVm::rescan,
                onRemove = { libraryVm.removeFolder(it) },
            )
        }
        screen == Screen.LICENSES -> {
            BackHandler { screen = cameFrom }
            LicensesScreen(onBack = { screen = cameFrom })
        }
        screen == Screen.HOME -> HomeScreen(
            state = library,
            snackbar = snackbar,
            actions = HomeActions(
                onOpenLibrary = { open(Screen.LIBRARY) },
                onAddGames = { folderPicker.launchSafely(null, context, "the folder picker") },
                onOpenSingleFile = { filePicker.launchSafely(arrayOf("*/*"), context) },
                onManageFolders = { open(Screen.FOLDERS) },
                onRescan = libraryVm::rescan,
                onResume = { denVm.playGame(it, resume = true) },
                onPlay = { denVm.playGame(it) }, // follows the Auto-resume setting
                hasAutoSave = libraryVm::hasAutoSave,
                resumePicture = libraryVm::resumePicture,
                patchName = { libraryVm.patchName(it) },
                onSetPatch = { game, uri -> libraryVm.setPatch(game, uri) },
                syncFolderName = syncFolder,
                onPickSyncFolder = { libraryVm.setSyncFolder(it) },
                onSyncNow = libraryVm::syncNow,
                onStopSync = libraryVm::stopSync,
                canExportSaves = isPro,
                onBackupAllSaves = { libraryVm.backupAllSaves(it) },
                onHowItWorks = denVm::showWelcome,
                onLicenses = { open(Screen.LICENSES) },
                familyApps = familyApps,
                familyFinds = familyFinds,
                onDismissFamilyFind = libraryVm::dismissFamilyFind,
                onCoverSettings = libraryVm::openCoverSettings,
            ),
        )
        else -> {
            BackHandler { screen = Screen.HOME }
            LibraryScreen(
                state = library,
                snackbar = snackbar,
                actions = LibraryActions(
                    onBack = { screen = Screen.HOME },
                    onAddFolder = { folderPicker.launchSafely(null, context, "the folder picker") },
                    onOpenSingleFile = { filePicker.launchSafely(arrayOf("*/*"), context) },
                    onManageFolders = { open(Screen.FOLDERS) },
                    onRescan = libraryVm::rescan,
                    onPlay = { denVm.playGame(it) }, // follows the Auto-resume setting
                    onToggleFavorite = { libraryVm.toggleFavorite(it) },
                    onQuery = libraryVm::setQuery,
                    onFilter = libraryVm::setFilter,
                    onSort = libraryVm::setSort,
                    onView = libraryVm::setView,
                    onSetCover = { game, uri -> libraryVm.setCover(game, uri) },
                    onGameSettings = { denVm.openGameSettings(it.id, it.displayTitle) },
                    ownSettings = ownSettingsCounts,
                    onCoverSettings = libraryVm::openCoverSettings,
                    onBootTestPattern = denVm::bootTestPattern,
                    onLicenses = { open(Screen.LICENSES) },
                    onHowItWorks = denVm::showWelcome,
                    onContinue = { denVm.playGame(it, resume = true) },
                    onStartFresh = { denVm.playGame(it, resume = false) },
                    hasAutoSave = libraryVm::hasAutoSave,
                    hasBatterySave = libraryVm::hasBatterySave,
                    canExportSaves = isPro, // read from the flow so the screen updates the moment Pro unlocks
                    onExportSrm = { game, uri -> libraryVm.exportSrm(game, uri) },
                    onImportSrm = { game, uri -> libraryVm.importSrm(game, uri) },
                    onBackupAllSaves = { libraryVm.backupAllSaves(it) },
                    onClearCover = { libraryVm.clearCover(it) },
                    isPro = isPro,
                    sellsPro = denVm.sellsPro,
                    onGoPro = denVm::openPro,
                    onDebugTogglePro = if (BuildConfig.DEBUG) denVm::debugCyclePro else null,
                    patchName = libraryVm::patchName,
                    patchVersion = patchVersion,
                    onSetPatch = { game, uri -> libraryVm.setPatch(game, uri) },
                    onRemovePatch = { libraryVm.removePatch(it) },
                    syncFolderName = syncFolder,
                    onPickSyncFolder = { libraryVm.setSyncFolder(it) },
                    onSyncNow = libraryVm::syncNow,
                    onStopSync = libraryVm::stopSync,
                ),
            )
        }
    }

    // First launch: three short cards (games, menu, saves). Reopen from the library's ⋮ menu.
    val welcomeOpen by denVm.welcomeOpen.collectAsStateWithLifecycle()
    if (welcomeOpen && !inGame) {
        WelcomeCards(onDone = denVm::closeWelcome)
    }

    // Cover art: asked once (after the welcome cards), and the Cover art settings dialog.
    val coverPrompt by libraryVm.coverPromptOpen.collectAsStateWithLifecycle()
    val coverSettings by libraryVm.coverSettingsOpen.collectAsStateWithLifecycle()
    val coverDownloadOn by libraryVm.coverDownloadOn.collectAsStateWithLifecycle()
    val coverProgress by libraryVm.coverProgress.collectAsStateWithLifecycle()
    if (coverPrompt && !welcomeOpen && !inGame) {
        CoverArtPrompt(onAnswer = libraryVm::answerCoverPrompt)
    } else if (coverSettings && !inGame) {
        CoverArtSettingsDialog(
            downloadOn = coverDownloadOn,
            progress = coverProgress,
            cacheBytes = libraryVm::coverCacheBytes,
            onDownloadChange = libraryVm::setCoverDownload,
            onRefresh = libraryVm::refreshCovers,
            onClearCache = { libraryVm.clearCoverCache() },
            onDismiss = libraryVm::closeCoverSettings,
        )
    }

    // "Game settings" for one game, from the library or the in-game Quick Menu (the game stays paused).
    gameSettingsView?.let { view ->
        GameSettingsSheet(view, onSet = denVm::setGameSetting, onClearAll = denVm::clearGameSettings, onClose = denVm::closeGameSettings)
    }

    // One-time "Rate 16-Bit Den?" card: home or library only, never during play or over a prompt.
    if (!inGame && (screen == Screen.HOME || screen == Screen.LIBRARY) && !welcomeOpen && !coverPrompt &&
        gameSettingsView == null && !proSheetOpen
    ) {
        com.quillandcell.bitden.review.ReviewPromptDialog()
    }

    // Drawn last so it sits above the library or the game (which stays paused while it's open).
    if (proSheetOpen && denVm.sellsPro) {
        ProUpgradeSheet(
            isPro = isPro,
            store = store,
            onBuy = denVm::buyPro,
            onRestore = denVm::restorePurchases,
            onDismiss = denVm::closePro,
        )
    }
}
