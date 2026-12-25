package com.quillandcell.bitden.ui

import android.app.Activity
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.bitden.DenApplication
import com.quillandcell.bitden.billing.StoreState
import com.quillandcell.bitden.cheats.CheatCodes
import com.quillandcell.bitden.cheats.CheatFiles
import com.quillandcell.bitden.data.db.CheatEntity
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.saves.SaveSlot
import com.quillandcell.bitden.emu.EmulatorState
import com.quillandcell.bitden.emu.PauseReason
import com.quillandcell.bitden.input.Controller
import com.quillandcell.bitden.input.ControllerMapping
import com.quillandcell.bitden.input.LayoutPair
import com.quillandcell.bitden.input.PadAction
import com.quillandcell.bitden.input.PortDevices
import com.quillandcell.bitden.input.TouchState
import com.quillandcell.bitden.settings.AppPreferences
import com.quillandcell.bitden.settings.DisplaySettings
import com.quillandcell.bitden.settings.GameKey
import com.quillandcell.bitden.settings.GameSettings
import com.quillandcell.bitden.settings.ProFeature
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.quillandcell.bitden.rom.RomPatcher

/**
 * Emulator side of the UI (playing a game). Unidirectional data flow: the UI renders
 * [emulatorState] / [message] and calls the intent functions; it never touches native code.
 */
class DenViewModel(private val app: DenApplication) : ViewModel() {
    private val session = app.session

    val emulatorState: StateFlow<EmulatorState> = session.state
    val quickMenuRequests: SharedFlow<Unit> = session.quickMenuRequests
    val controllers: StateFlow<List<Controller>> = app.controllers.controllers
    val swapPlayers: StateFlow<Boolean> = app.controllers.swapPlayers
    fun setSwapPlayers(swap: Boolean) = app.controllers.setSwapPlayers(swap)
    val sessionMessages: SharedFlow<String> = session.messages

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    // ------------------------------------------------------------------ Pro ---------------

    val isPro: StateFlow<Boolean> = app.entitlements.isPro
    val store: StateFlow<StoreState> = app.proStore.state
    val sellsPro: Boolean get() = app.proStore.sellsPro

    fun buyPro(activity: Activity) = app.proStore.purchase(activity)
    fun restorePurchases() = app.proStore.refresh(userInitiated = true)
    fun clearStoreMessage() = app.proStore.clearMessage()

    private val _proSheetOpen = MutableStateFlow(false)
    /** The "16-Bit Den Pro" sheet. Any locked feature opens it; DenApp draws it on top of everything. */
    val proSheetOpen: StateFlow<Boolean> = _proSheetOpen.asStateFlow()
    fun openPro() { if (sellsPro) _proSheetOpen.value = true }
    fun closePro() { _proSheetOpen.value = false; clearStoreMessage() }

    /** Debug builds only (library ⋮ menu): flips Free/Pro without buying, and says what it did. */
    fun debugCyclePro() { _message.value = cycleDebugPro() }

    /** Debug builds: real → pretend Free → pretend Pro → real. */
    fun cycleDebugPro(): String {
        val next = when (app.entitlements.debugOverrideValue) {
            null -> false
            false -> true
            true -> null
        }
        app.entitlements.setDebugOverride(next)
        return when (next) { null -> "Real purchase state"; false -> "Pretending: Free"; true -> "Pretending: Pro" }
    }

    // ------------------------------------------------------------------ launching ---------

    /**
     * Plays a library game. Its battery save is files/saves/<saveName>.srm.
     * [resume]: true = continue from the auto-save, false = power on, null = follow the setting.
     */
    fun playGame(game: GameEntity, resume: Boolean? = null) {
        viewModelScope.launch {
            app.library.markPlayed(game.id)
            val patch = withContext(Dispatchers.IO) { app.patches.active(game.id) }
            val saveName = RomPatcher.patchedSaveName(game.saveName, patch?.name)
            session.launch(game.displayTitle, game.id, saveName, resume) {
                app.romImporter.prepareFromUri(Uri.parse(game.documentUri), game.fileName, saveName, game.displayTitle, patch)
            }
        }
    }

    /** A file picked on its own: added to the library (so it keeps its save), then played. */
    fun openSingleFile(uri: Uri) {
        viewModelScope.launch {
            runCatching { app.library.addSingleFile(uri) }
                .onSuccess { playGame(it) }
                .onFailure { _message.value = it.message ?: "Couldn't open that file" }
        }
    }

    fun bootTestPattern() {
        viewModelScope.launch {
            session.launch("Den Test Pattern", gameId = null, saveName = null) {
                app.romImporter.prepareFromAsset(TEST_PATTERN_ASSET, saveName = "den_test_pattern", title = "Den Test Pattern")
            }
        }
    }

    fun closeGame() = viewModelScope.launch { session.stop() }

    fun reset() = viewModelScope.launch { session.reset() }

    // ------------------------------------------------------------------ pausing -----------

    fun togglePause() = viewModelScope.launch { session.toggleUserPause() }

    /** App went to the background / came back. Backgrounding always pauses (and saves SRAM). */

    /** The Quick Menu / layout editor pauses the game while it's open. */
    fun setMenuOpen(open: Boolean) = viewModelScope.launch { session.setPauseReason(PauseReason.MENU, open) }

    // ------------------------------------------------------------------ save states -------

    suspend fun saveSlots(): List<SaveSlot> = session.listSaveSlots()
    fun saveState(slot: Int?) = viewModelScope.launch { session.saveState(slot) }
    fun loadState(slot: Int) = viewModelScope.launch { session.loadState(slot) }
    suspend fun deleteState(slot: Int) = session.deleteState(slot)
    fun startFresh() = viewModelScope.launch { session.startFresh() }
    fun dismissResumeNotice() = session.dismissResumeNotice()
    fun useCurrentFrameAsCover() = viewModelScope.launch { session.useCurrentFrameAsCover() }

    // ------------------------------------------------------------------ cheats ------------

    fun cheats(gameId: Long) = app.database.cheats().observeForGame(gameId)

    /** Adds or edits a cheat. Returns an error message if the code isn't valid. */
    suspend fun saveCheat(gameId: Long, existing: CheatEntity?, description: String, code: String): String? {
        val parsed = CheatCodes.parse(code)
        if (parsed is CheatCodes.Result.Invalid) return parsed.message
        val format = (parsed as CheatCodes.Result.Valid).format
        val cheat = existing?.copy(description = description.ifBlank { code.trim() }, code = code.trim(), format = format)
            ?: CheatEntity(gameId = gameId, description = description.ifBlank { code.trim() }, code = code.trim(), format = format)
        app.database.cheats().upsert(cheat)
        session.refreshCheats()
        return null
    }

    /** Adds every usable cheat from a RetroArch / Snes9x / bsnes cheat file. */
    fun importCheats(gameId: Long, source: Uri) = viewModelScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val bytes = app.contentResolver.openInputStream(source)?.use { com.quillandcell.bitden.saves.SaveFiles.readAtMost(it, 1024 * 1024) }
                    ?: error("Couldn't read that file")
                val parsed = CheatFiles.parse(bytes)
                for (e in parsed.entries) {
                    val format = (CheatCodes.parse(e.code) as CheatCodes.Result.Valid).format
                    app.database.cheats().upsert(
                        CheatEntity(gameId = gameId, description = e.description.take(80), code = e.code, format = format, enabled = e.enabled),
                    )
                }
                parsed
            }
        }
        result.onSuccess { r ->
            session.refreshCheats()
            session.notify(
                when {
                    r.entries.isEmpty() -> "No cheats this app can use were found in that file"
                    r.skipped > 0 -> "Imported ${r.entries.size} cheats (${r.skipped} skipped: codes for other systems or formats)"
                    else -> "Imported ${r.entries.size} cheat${if (r.entries.size == 1) "" else "s"}"
                },
            )
        }.onFailure { session.notify("Couldn't import: ${it.message}") }
    }

    fun setCheatEnabled(cheat: CheatEntity, enabled: Boolean) = viewModelScope.launch {
        app.database.cheats().upsert(cheat.copy(enabled = enabled))
        session.refreshCheats()
    }

    fun deleteCheat(cheat: CheatEntity) = viewModelScope.launch {
        app.database.cheats().delete(cheat)
        session.refreshCheats()
    }

    // ------------------------------------------------------------------ settings ----------

    fun updateDisplay(change: (DisplaySettings) -> DisplaySettings) = viewModelScope.launch { session.updateDisplay(change) }

    /** [thisGameOnly]: the player picked "This game only" for a new layout. */
    fun updateLayouts(layouts: LayoutPair, thisGameOnly: Boolean = false) =
        viewModelScope.launch { session.updateLayouts(layouts, thisGameOnly) }

    // ------------------------------------------------------------------ Game settings -----

    private val _gameSettings = MutableStateFlow<GameSettingsView?>(null)
    /** The open "Game settings" sheet, or null. */
    val gameSettings: StateFlow<GameSettingsView?> = _gameSettings.asStateFlow()

    /** How many settings of its own each game has ("N settings just for this game"). */
    val gameSettingsCounts: StateFlow<Map<Long, Int>> =
        app.settings.ownCounts().stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun openGameSettings(gameId: Long, title: String) = viewModelScope.launch {
        _gameSettings.value = GameSettingsView(
            gameId, title, app.settings.forGame(gameId), app.settings.globals(),
            canUseShaderPack = app.entitlements.has(ProFeature.SHADER_PACK),
        )
    }

    /** Gives the open game its own [value] for [key], or (null) "Same as all games". */
    fun setGameSetting(key: GameKey, value: Any?) = viewModelScope.launch {
        val v = _gameSettings.value ?: return@launch
        val settings = app.settings.setOwn(v.gameId, key, value)
        _gameSettings.value = v.copy(settings = settings, global = app.settings.globals())
        session.reloadGameSettings(v.gameId)
    }

    /** "Use all-games settings". */
    fun clearGameSettings() = viewModelScope.launch {
        val v = _gameSettings.value ?: return@launch
        val settings = app.settings.clearOwn(v.gameId)
        _gameSettings.value = v.copy(settings = settings, global = settings)
        session.reloadGameSettings(v.gameId)
    }

    fun closeGameSettings() { _gameSettings.value = null }

    fun updatePrefs(change: (AppPreferences) -> AppPreferences) = viewModelScope.launch { session.updatePrefs(change) }
    fun setPictureOrientation(landscape: Boolean) = session.setPictureOrientation(landscape)

    // First-run "how it works" cards.
    private val _welcomeOpen = MutableStateFlow(!app.globalSettings.welcomeSeen)
    val welcomeOpen: StateFlow<Boolean> = _welcomeOpen.asStateFlow()
    fun showWelcome() { _welcomeOpen.value = true }
    fun closeWelcome() {
        app.globalSettings.welcomeSeen = true
        _welcomeOpen.value = false
    }

    // ------------------------------------------------------------------ touch -------------

    private var touchRewind = false

    /** Every touch update from the on-screen controls. */
    // ---- what's plugged in (multitap, Super Scope, mouse) and touch aiming ----
    fun setPortDevices(devices: PortDevices) = viewModelScope.launch { session.setPortDevices(devices) }
    fun setPointer(x: Int, y: Int, down: Boolean, buttons: Int) = session.setPointer(x, y, down, buttons)
    fun addMouseMotion(dx: Int, dy: Int) = session.addMouseMotion(dx, dy)
    fun setMouseButtons(buttons: Int) = session.setMouseButtons(buttons)
    fun afterDelay(ms: Long, block: () -> Unit) = viewModelScope.launch { kotlinx.coroutines.delay(ms); block() }

    fun onTouch(state: TouchState) {
        session.setTouchMask(state.buttons)
        if (state.rewindHeld != touchRewind) {
            touchRewind = state.rewindHeld
            session.setRewinding(state.rewindHeld)
        }
    }

    fun toggleFastForward() = session.toggleFastForward()

    fun rewindSeconds(): Double = session.rewindSeconds()

    // ------------------------------------------------------------------ controllers -------

    fun mappingFor(controller: Controller): ControllerMapping = app.controllers.mappingFor(controller.descriptor)

    /** Waits for the player to press a button on any controller, then binds it to [action]. */
    fun captureBinding(action: PadAction, onDone: () -> Unit) {
        app.controllers.startCapture { controller, keyCode ->
            val updated = app.controllers.mappingFor(controller.descriptor).bind(action, keyCode)
            app.controllers.setMapping(controller.descriptor, updated)
            onDone()
        }
    }

    fun cancelCapture() = app.controllers.cancelCapture()

    /** Key events that arrive in a dialog window (remapping screen). */
    fun tryCapture(event: android.view.KeyEvent): Boolean = app.controllers.tryCapture(event)

    fun resetMapping(controller: Controller) = app.controllers.resetMapping(controller.descriptor)

    /** Clears both our own message and a failed launch. */
    fun dismissMessage() {
        _message.value = null
        session.clearFailure()
    }

    companion object {
        const val TEST_PATTERN_ASSET = "testrom/den_test_pattern.sfc"
    }
}

/** What the "Game settings" sheet shows: one game's resolved settings and the global ones. */
data class GameSettingsView(
    val gameId: Long,
    val title: String,
    val settings: GameSettings,
    val global: GameSettings,
    val canUseShaderPack: Boolean,
)
