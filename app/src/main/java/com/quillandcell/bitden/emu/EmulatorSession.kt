package com.quillandcell.bitden.emu

import android.content.Context
import com.quillandcell.bitden.cheats.CheatCodes
import com.quillandcell.bitden.data.db.CheatDao
import com.quillandcell.bitden.input.LayoutPair
import com.quillandcell.bitden.input.PortDevice
import com.quillandcell.bitden.input.PortDevices
import com.quillandcell.bitden.saves.SaveFiles
import com.quillandcell.bitden.saves.SaveSlot
import com.quillandcell.bitden.saves.SaveSync
import com.quillandcell.bitden.saves.SaveStateStore
import com.quillandcell.bitden.rom.ImportedRom
import com.quillandcell.bitden.rom.SnesHeader
import com.quillandcell.bitden.review.ReviewPrompt
import com.quillandcell.bitden.settings.AppPreferences
import com.quillandcell.bitden.settings.DisplaySettings
import com.quillandcell.bitden.settings.Entitlements
import com.quillandcell.bitden.settings.GameKey
import com.quillandcell.bitden.settings.GameSettings
import com.quillandcell.bitden.settings.ProFeature
import com.quillandcell.bitden.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Why the game is paused. It runs only when there is no reason left. */
enum class PauseReason {
    USER,        // pause button
    BACKGROUND,  // app not visible
    AUDIO_FOCUS, // phone call / another app took the audio
    MENU,        // Quick Menu or layout editor open
}

/** What the emulator is doing. The UI only renders this; it never pokes native state itself. */
sealed interface EmulatorState {
    data object Idle : EmulatorState
    data class Loading(val title: String) : EmulatorState
    data class Running(
        val title: String,
        val header: SnesHeader?,
        val gameId: Long?,
        /** Battery save / save-state name; null for the built-in test pattern (no saves). */
        val saveName: String?,
        /** This game's settings: its own value where it has one, the global one otherwise. */
        val settings: GameSettings,
        val pauseReasons: Set<PauseReason> = emptySet(),
        /** 1 = normal, 2 or 4 = fast-forward. */
        val speed: Int = 1,
        /** True while rewind is held. */
        val rewinding: Boolean = false,
        val canRewind: Boolean = true,
        val canFastForward: Boolean = true,
        val canUseShaderPack: Boolean = true,
        val canUseUnlimitedStates: Boolean = true,
        val canUseCheats: Boolean = true,
        /** The game started from its auto-save (show "Start fresh"). */
        val resumedFromAutoSave: Boolean = false,
        /** What's plugged into the two controller ports (controllers, multitap, Super Scope, mouse). */
        val ports: PortDevices = PortDevices.DEFAULT,
    ) : EmulatorState {
        val paused get() = pauseReasons.isNotEmpty()
        val display get() = settings.display
        val prefs: AppPreferences get() = settings.prefs
    }
    data class Failed(val message: String) : EmulatorState
}

/**
 * App-wide owner of the one emulator instance (libretro allows one core per process).
 * Lives in [com.quillandcell.bitden.DenApplication], so it survives rotation and folding.
 *
 * All blocking native calls run on one background lane ([nativeLane]) in order, so the UI
 * thread never waits on the emulator.
 */
class EmulatorSession(
    context: Context,
    private val settingsRepo: SettingsRepository,
    private val entitlements: Entitlements,
    private val saveStates: SaveStateStore,
    private val saveFiles: SaveFiles,
    private val cheats: CheatDao,
    /** Optional save-sync folder (battery saves mirrored for another device). */
    private val saveSync: SaveSync? = null,
    /** Reports play time (seconds actually running, not paused) for the library. */
    private val onPlayTime: suspend (gameId: Long, seconds: Long) -> Unit = { _, _ -> },
) {
    private val appContext = context.applicationContext
    private val audioFocus = AudioFocusController(appContext) { reason, active -> onAudioFocus(reason, active) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val nativeLane = Dispatchers.IO.limitedParallelism(1)

    /** For callbacks that arrive outside a coroutine (audio focus). */
    private val sessionScope = CoroutineScope(SupervisorJob() + nativeLane)

    private val _state = MutableStateFlow<EmulatorState>(EmulatorState.Idle)
    val state: StateFlow<EmulatorState> = _state.asStateFlow()

    /** Controller hotkey (or anything else) asking the UI to open the Quick Menu. */
    private val _quickMenuRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val quickMenuRequests: SharedFlow<Unit> = _quickMenuRequests.asSharedFlow()

    /** Short confirmations for a snackbar ("Saved to slot 2"). */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var coreReady = false
    @Volatile private var gameLoaded = false

    private var currentGameId: Long? = null
    private var currentSaveName: String? = null
    private var runningSinceNanos = 0L   // 0 = not counting (paused / no game)
    private var playedNanos = 0L
    /** Seconds played in the current game session (for the one-time review prompt). */
    private var sessionSeconds = 0L

    private val touchMask = AtomicInteger(0)
    /** Controller buttons per player: [0] = player 1 ... [4] = player 5 (multitap). */
    private val gamepadMasks = java.util.concurrent.atomic.AtomicIntegerArray(5)

    /** Battery saves (.srm). Standard format: can be exported to/imported from PC emulators. */
    val saveDir: File get() = File(appContext.filesDir, "saves").apply { mkdirs() }

    /** Optional files the user supplies (e.g. coprocessor firmware). Never bundled. */
    val systemDir: File get() = File(appContext.filesDir, "system").apply { mkdirs() }

    private val running get() = _state.value as? EmulatorState.Running

    /** Whether the activity is in the foreground. Set by MainActivity, read when a launch ends. */
    @Volatile private var appVisible = true

    /**
     * Called from MainActivity.onResume/onPause. Records the state at once (a game that
     * finishes loading while we're in the background starts paused), then applies it.
     * Order-independent: the coroutine applies whatever the latest value is.
     */
    fun setAppVisible(visible: Boolean, scope: CoroutineScope) {
        appVisible = visible
        scope.launch { setPauseReason(PauseReason.BACKGROUND, !appVisible) }
    }

    // ------------------------------------------------------------------ lifecycle ---------

    /**
     * Stops any running game, then [prepare]s the ROM (copies it to cache/run) and starts it.
     * The old game is stopped *before* its temporary copy is replaced.
     */
    /**
     * @param saveName the game's stable save name (null = no saves, e.g. the test pattern)
     * @param resume true = start from the auto-save, false = power on, null = follow the setting
     */
    suspend fun launch(
        title: String,
        gameId: Long?,
        saveName: String?,
        resume: Boolean? = null,
        prepare: suspend () -> ImportedRom,
    ) = withContext(nativeLane) {
        stopLocked()
        _state.value = EmulatorState.Loading(title)
        val rom = try {
            prepare()
        } catch (e: Exception) {
            _state.value = EmulatorState.Failed(e.message ?: "Couldn't open $title")
            return@withContext
        }
        if (!coreReady) {
            NativeBridge.nativeInit(NativeBridge.CORE_LIBRARY, systemDir.absolutePath, saveDir.absolutePath)?.let {
                _state.value = EmulatorState.Failed("Couldn't start the emulator core: $it")
                return@withContext
            }
            coreReady = true
        }
        val settings = settingsRepo.forGame(gameId)
        val prefs = settings.prefs
        // A newer copy of the battery save in the sync folder (from a PC, say) wins.
        if (saveName != null && saveSync?.pull(saveName) == true) _messages.tryEmit("Using the newer save from your sync folder")
        val ports = saveName?.let { settingsRepo.global.portDevices(it) } ?: PortDevices.DEFAULT
        applyPorts(ports)
        // Core options must be set before the game loads (overscan changes the picture size).
        applyCoreOptions(settings.display)
        NativeBridge.nativeLoadGame(rom.file.absolutePath)?.let {
            _state.value = EmulatorState.Failed("Couldn't open $title: $it")
            return@withContext
        }
        gameLoaded = true
        currentGameId = gameId
        playedNanos = 0
        sessionSeconds = 0
        clearInput()
        applyDisplay(settings.display)
        NativeBridge.nativeSetRewindConfig(REWIND_BUDGET_MB, REWIND_SNAPSHOT_INTERVAL)
        NativeBridge.nativeSetRewindEnabled(prefs.rewindEnabled && entitlements.has(ProFeature.REWIND))
        NativeBridge.nativeSetRewinding(false)
        NativeBridge.nativeSetSpeed(1)
        NativeBridge.nativeSetTurbo(prefs.turboButtons)
        applyPicture(prefs)
        applyAudio(prefs)
        currentSaveName = saveName
        applyCheatsLocked(gameId)
        // Auto-resume: continue from slot 0 (the automatic save made when the game was left).
        // Done before the emulation thread starts, so no power-on frames play first.
        val wantResume = resume ?: prefs.autoResume
        var resumed = false
        if (wantResume && saveName != null && saveStates.hasAutoSave(saveName)) {
            val error = saveStates.load(saveName, SaveSlot.AUTO_SLOT)
            resumed = error == null
            if (error != null) _messages.tryEmit("Couldn't resume: $error")
        }
        NativeBridge.nativeStart()
        startCounting()
        val focused = audioFocus.request()
        val startReasons = buildSet {
            if (!focused) add(PauseReason.AUDIO_FOCUS)
            if (!appVisible) add(PauseReason.BACKGROUND) // Home pressed while the game was loading
        }
        _state.value = EmulatorState.Running(
            title = title, header = rom.header, gameId = gameId, saveName = saveName, settings = settings,
            resumedFromAutoSave = resumed,
            canUseUnlimitedStates = entitlements.has(ProFeature.UNLIMITED_SAVE_STATES),
            canUseCheats = entitlements.has(ProFeature.CHEATS),
            pauseReasons = startReasons,
            canRewind = entitlements.has(ProFeature.REWIND),
            canFastForward = entitlements.has(ProFeature.FAST_FORWARD),
            canUseShaderPack = entitlements.has(ProFeature.SHADER_PACK),
            ports = ports,
        )
        if (startReasons.isNotEmpty()) applyPausedLocked(true)
    }

    suspend fun stop() = withContext(nativeLane) {
        stopLocked()
        _state.value = EmulatorState.Idle
    }

    suspend fun reset() = withContext(nativeLane) {
        if (gameLoaded) NativeBridge.nativeReset()
    }

    private suspend fun stopLocked() {
        if (!gameLoaded) return
        autoSaveLocked()  // slot 0: "where you left off"
        audioFocus.abandon()
        NativeBridge.nativeStop()        // stops the emulation thread and the audio stream
        NativeBridge.nativeUnloadGame()  // bsnes writes <game>.srm here (save guard applies)
        currentSaveName?.let { saveSync?.push(it) }
        gameLoaded = false
        stopCounting()
        reportPlayTime()
        // A real game (not the test pattern) played for 5+ minutes counts toward the review prompt.
        if (currentGameId != null) ReviewPrompt.recordSession(appContext, sessionSeconds)
        sessionSeconds = 0
        currentGameId = null
        currentSaveName = null
        clearInput()
    }

    fun clearFailure() {
        _state.update { if (it is EmulatorState.Failed) EmulatorState.Idle else it }
    }

    // ------------------------------------------------------------------ pausing -----------

    /** Adds or removes one reason to be paused. Pausing also writes the battery save. */
    suspend fun setPauseReason(reason: PauseReason, active: Boolean) = withContext(nativeLane) {
        val current = running ?: return@withContext
        val reasons = if (active) current.pauseReasons + reason else current.pauseReasons - reason
        if (reasons == current.pauseReasons) return@withContext
        val wasPaused = current.paused
        _state.update { if (it is EmulatorState.Running) it.copy(pauseReasons = reasons) else it }
        val nowPaused = reasons.isNotEmpty()
        if (nowPaused != wasPaused) applyPausedLocked(nowPaused)
        // Sent to the background: Android may kill us there, so save "where you left off",
        // and hand the battery save to the sync folder.
        if (reason == PauseReason.BACKGROUND && active) {
            autoSaveLocked()
            val name = currentSaveName
            if (saveSync != null && name != null && gameLoaded) {
                NativeBridge.nativeFlushSram()
                saveSync.push(name)
            }
        }
    }

    private suspend fun applyPausedLocked(paused: Boolean) {
        if (!gameLoaded) return
        NativeBridge.nativeSetPaused(paused)
        if (paused) {
            stopCounting()
            reportPlayTime() // the app may be killed while in the background
            setRewindingNative(false)
        } else {
            startCounting()
        }
    }

    /** Pause button. Resuming also takes the audio back (e.g. after a music app took it). */
    suspend fun toggleUserPause() {
        val r = running ?: return
        val pausedByUserOrAudio = PauseReason.USER in r.pauseReasons || PauseReason.AUDIO_FOCUS in r.pauseReasons
        if (pausedByUserOrAudio) {
            audioFocus.request()
            setPauseReason(PauseReason.AUDIO_FOCUS, false)
            setPauseReason(PauseReason.USER, false)
        } else {
            setPauseReason(PauseReason.USER, true)
        }
    }

    private fun onAudioFocus(event: AudioFocusController.Event, active: Boolean) {
        // Called on the main thread by AudioManager.
        sessionScope.launch {
            when (event) {
                // Short interruption (call, navigation prompt): pause, resume automatically.
                AudioFocusController.Event.TRANSIENT_LOSS -> setPauseReason(PauseReason.AUDIO_FOCUS, active)
                // Another app took over (music player started): stay paused until the player
                // taps Resume, like any media app.
                AudioFocusController.Event.PERMANENT_LOSS -> if (active) {
                    setPauseReason(PauseReason.USER, true)
                    setPauseReason(PauseReason.AUDIO_FOCUS, false)
                }
            }
        }
    }

    // ------------------------------------------------------------------ save states -------

    private suspend fun autoSaveLocked() {
        val name = currentSaveName ?: return
        if (!settingsRepo.global.app.autoSave) return
        saveStates.save(name, SaveSlot.AUTO_SLOT)
    }

    suspend fun listSaveSlots(): List<SaveSlot> {
        val name = running?.saveName ?: return emptyList()
        return saveStates.slots(name)
    }

    /** Saves into [slot] (null = a new slot). Free version: slot 1 only. */
    suspend fun saveState(slot: Int?) = withContext(nativeLane) {
        val r = running ?: return@withContext
        val name = r.saveName ?: return@withContext
        val target = slot ?: if (r.canUseUnlimitedStates) saveStates.nextFreeSlot(name) else 1
        if (target > 1 && !r.canUseUnlimitedStates) return@withContext
        val error = saveStates.save(name, target)
        _messages.tryEmit(error?.let { "Couldn't save: $it" } ?: "Saved to slot $target")
    }

    suspend fun loadState(slot: Int) = withContext(nativeLane) {
        val name = running?.saveName ?: return@withContext
        val error = saveStates.load(name, slot)
        _messages.tryEmit(
            error?.let { "Couldn't load: $it" }
                ?: if (slot == SaveSlot.AUTO_SLOT) "Loaded the auto-save" else "Loaded slot $slot",
        )
        if (error == null) _state.update { if (it is EmulatorState.Running) it.copy(resumedFromAutoSave = false) else it }
    }

    suspend fun deleteState(slot: Int) = withContext(nativeLane) {
        val name = running?.saveName ?: return@withContext
        saveStates.delete(name, slot)
    }

    /** "Start fresh" after an auto-resume: power-cycle the game (the battery save stays). */
    suspend fun startFresh() = withContext(nativeLane) {
        if (!gameLoaded) return@withContext
        NativeBridge.nativeReset()
        _state.update { if (it is EmulatorState.Running) it.copy(resumedFromAutoSave = false) else it }
    }

    fun dismissResumeNotice() {
        _state.update { if (it is EmulatorState.Running) it.copy(resumedFromAutoSave = false) else it }
    }

    /** Uses the current picture as this game's library cover. */
    suspend fun useCurrentFrameAsCover() = withContext(nativeLane) {
        val r = running ?: return@withContext
        val gameId = r.gameId ?: return@withContext
        val name = r.saveName ?: return@withContext
        val bmp = SaveStateStore.captureFrame() ?: return@withContext
        runCatching { saveFiles.setCover(gameId, name, bmp) }
            .onSuccess { _messages.tryEmit("Cover updated") }
            .onFailure { _messages.tryEmit("Couldn't save the cover") }
        bmp.recycle()
    }

    // ------------------------------------------------------------------ cheats ------------

    /** Re-applies the game's enabled cheats (after the cheat list changes). */
    suspend fun refreshCheats() = withContext(nativeLane) { applyCheatsLocked(currentGameId) }

    private suspend fun applyCheatsLocked(gameId: Long?) {
        if (!gameLoaded) return
        val codes = if (gameId != null && entitlements.has(ProFeature.CHEATS)) {
            cheats.enabledForGame(gameId).flatMap { cheat ->
                (CheatCodes.parse(cheat.code) as? CheatCodes.Result.Valid)?.codes ?: emptyList()
            }
        } else {
            emptyList()
        }
        NativeBridge.nativeSetCheats(codes.toTypedArray())
    }

    /** True if [saveName]'s game is running right now (its .srm must not be replaced). */
    fun isRunning(saveName: String): Boolean = gameLoaded && currentSaveName == saveName

    // ------------------------------------------------------------------ settings ----------

    /** Changes picture/emulation settings: this game's own value where it has one, else the global one. */
    suspend fun updateDisplay(change: (DisplaySettings) -> DisplaySettings) = withContext(nativeLane) {
        val r = running ?: return@withContext
        var display = change(r.display)
        if (!entitlements.has(ProFeature.SHADER_PACK) && display.shader in PRO_SHADERS) {
            display = display.copy(shader = ShaderMode.SHARP_BILINEAR)
        }
        applySettingsLocked(r, settingsRepo.save(r.gameId, r.settings.copy(display = display)))
    }

    /**
     * New touch layouts from the layout editor. [thisGameOnly] true gives the game its own layout;
     * otherwise the game's own layout is updated if it has one, else the global one.
     */
    suspend fun updateLayouts(layouts: LayoutPair, thisGameOnly: Boolean = false) = withContext(nativeLane) {
        val r = running ?: return@withContext
        val gameId = r.gameId
        val settings = if (thisGameOnly && gameId != null) settingsRepo.setOwn(gameId, GameKey.TOUCH_LAYOUT, layouts)
        else settingsRepo.save(gameId, r.settings.copy(layouts = layouts))
        applySettingsLocked(r, settings)
    }

    /** "Game settings" changed something for [gameId]: if it's the one running, apply it straight away. */
    suspend fun reloadGameSettings(gameId: Long) = withContext(nativeLane) {
        val r = running ?: return@withContext
        if (r.gameId != gameId) return@withContext
        applySettingsLocked(r, settingsRepo.forGame(r.gameId))
    }

    /** App preferences (rewind, fast-forward speed, haptics ...): this game's own value where it has one. */
    suspend fun updatePrefs(change: (AppPreferences) -> AppPreferences) = withContext(nativeLane) {
        val r = running
        if (r == null) {
            settingsRepo.global.app = change(settingsRepo.global.app)
            return@withContext
        }
        applySettingsLocked(r, settingsRepo.save(r.gameId, r.settings.copy(prefs = change(r.prefs))))
    }

    /** Puts [settings] into effect for the running game [r] (only what changed). */
    private fun applySettingsLocked(r: EmulatorState.Running, settings: GameSettings) {
        val old = r.settings
        val d = settings.display
        if (d.cropOverscan != old.display.cropOverscan || d.runAhead != old.display.runAhead) applyCoreOptions(d)
        applyDisplay(d)
        val prefs = settings.prefs
        if (gameLoaded) {
            NativeBridge.nativeSetRewindEnabled(prefs.rewindEnabled && entitlements.has(ProFeature.REWIND))
            NativeBridge.nativeSetTurbo(prefs.turboButtons)
            if (r.speed > 1 && prefs.fastForwardSpeed != old.prefs.fastForwardSpeed) NativeBridge.nativeSetSpeed(prefs.fastForwardSpeed)
        }
        applyPicture(prefs)
        applyAudio(prefs)
        _state.update {
            if (it !is EmulatorState.Running) it
            else it.copy(settings = settings, speed = if (it.speed > 1) prefs.fastForwardSpeed else it.speed)
        }
    }

    // The screen tells us which way the phone is held; each orientation has its own placement.
    @Volatile private var landscape = true

    fun setPictureOrientation(landscape: Boolean) {
        this.landscape = landscape
        applyPicture(running?.prefs ?: settingsRepo.global.app)
    }

    private fun applyPicture(prefs: AppPreferences) {
        val p = prefs.picture(landscape)
        NativeBridge.nativeSetPicturePlacement(p.sizePercent, p.position)
    }

    private fun applyAudio(prefs: AppPreferences) {
        NativeBridge.nativeSetVolume(prefs.volume)
        NativeBridge.nativeSetLargeAudioBuffer(prefs.bluetoothAudio)
    }

    private fun applyDisplay(d: DisplaySettings) {
        NativeBridge.nativeSetAspectMode(d.aspect.nativeValue)
        NativeBridge.nativeSetIntegerScale(d.integerScale)
        val shader = if (d.shader in PRO_SHADERS && !entitlements.has(ProFeature.SHADER_PACK)) ShaderMode.SHARP_BILINEAR else d.shader
        NativeBridge.nativeSetShader(shader.nativeValue)
    }

    private fun applyCoreOptions(d: DisplaySettings) {
        NativeBridge.nativeSetOption("bsnes_ppu_show_overscan", if (d.cropOverscan) "OFF" else "ON")
        NativeBridge.nativeSetOption("bsnes_run_ahead_frames", if (d.runAhead) "1" else "OFF")
    }

    // ------------------------------------------------------------------ Pro unlock ---------

    /** Pro was bought (or refunded) while a game runs: switch features on/off right away. */
    suspend fun onEntitlementsChanged() = withContext(nativeLane) {
        val r = running ?: return@withContext
        val canRewind = entitlements.has(ProFeature.REWIND)
        val canFastForward = entitlements.has(ProFeature.FAST_FORWARD)
        NativeBridge.nativeSetRewindEnabled(r.prefs.rewindEnabled && canRewind)
        if (!canFastForward && r.speed > 1) NativeBridge.nativeSetSpeed(1)
        if (!canRewind) setRewindingNative(false)
        _state.update {
            if (it !is EmulatorState.Running) it else it.copy(
                canRewind = canRewind,
                canFastForward = canFastForward,
                canUseShaderPack = entitlements.has(ProFeature.SHADER_PACK),
                canUseUnlimitedStates = entitlements.has(ProFeature.UNLIMITED_SAVE_STATES),
                canUseCheats = entitlements.has(ProFeature.CHEATS),
                speed = if (canFastForward) it.speed else 1,
            )
        }
        applyDisplay(r.display)       // CRT/LCD fall back to Sharp bilinear without Pro
        applyCheatsLocked(currentGameId)
    }

    // ------------------------------------------------------------------ speed & rewind ----

    /** 1 = normal; anything else = fast-forward at the chosen speed (sound muted). */
    fun setFastForward(on: Boolean) {
        val r = running ?: return
        if (on && !r.canFastForward) return
        val speed = if (on) r.prefs.fastForwardSpeed else 1
        NativeBridge.nativeSetSpeed(speed)
        _state.update { if (it is EmulatorState.Running) it.copy(speed = speed) else it }
    }

    fun toggleFastForward() {
        val r = running ?: return
        setFastForward(r.speed == 1)
    }

    /** Hold-to-rewind. Battery saves on disk are never overwritten by a rewind. */
    fun setRewinding(held: Boolean) {
        val r = running ?: return
        setRewindingNative(held && r.canRewind && r.prefs.rewindEnabled && !r.paused)
    }

    private fun setRewindingNative(held: Boolean) {
        if (!gameLoaded) return
        NativeBridge.nativeSetRewinding(held)
        _state.update { if (it is EmulatorState.Running && it.rewinding != held) it.copy(rewinding = held) else it }
    }

    /** Seconds of history available to rewind right now. */
    fun rewindSeconds(): Double = if (gameLoaded) NativeBridge.nativeRewindSeconds() else 0.0

    fun requestQuickMenu() {
        if (running != null) _quickMenuRequests.tryEmit(Unit)
    }

    // ------------------------------------------------------------------ input -------------

    /** Touch controls always play as player 1. */
    fun setTouchMask(mask: Int) {
        if (touchMask.getAndSet(mask) != mask) pushInput()
    }

    /** [player] 0 = player 1 ... 4 = player 5. The core asks for player n as input port n. */
    fun setGamepadMask(player: Int, mask: Int) {
        if (player !in 0 until MAX_PLAYERS) return
        if (gamepadMasks.getAndSet(player, mask) != mask) pushInput()
    }

    private fun clearInput() {
        touchMask.set(0)
        for (i in 0 until MAX_PLAYERS) gamepadMasks.set(i, 0)
        pushInput()
    }

    private fun pushInput() {
        if (!coreReady) return
        NativeBridge.nativeSetButtons(0, touchMask.get() or gamepadMasks.get(0))
        for (i in 1 until MAX_PLAYERS) NativeBridge.nativeSetButtons(i, gamepadMasks.get(i))
    }

    // ------------------------------------------------------------------ ports -------------

    /** How many controller players the running game has (1, 2, or 5 with the multitap). */
    fun players(): Int = running?.ports?.players ?: 2

    /** Plugs a different device into a port for the running game (remembered per game). */
    suspend fun setPortDevices(devices: PortDevices) = withContext(nativeLane) {
        val r = running ?: return@withContext
        r.saveName?.let { settingsRepo.global.setPortDevices(it, devices) }
        applyPorts(devices)
        clearInput()
        _state.update { if (it is EmulatorState.Running) it.copy(ports = devices) else it }
    }

    private fun applyPorts(p: PortDevices) {
        NativeBridge.nativeSetPortDevice(0, p.port1.nativeId)
        NativeBridge.nativeSetPortDevice(1, p.port2.nativeId)
        // bsnes reads the Super Scope from the touchscreen only with this option on.
        NativeBridge.nativeSetOption("bsnes_touchscreen_lightgun", if (p.port2 == PortDevice.SUPER_SCOPE) "ON" else "OFF")
        NativeBridge.nativeSetPointer(0, 0, false, 0)
        NativeBridge.nativeSetMouseButtons(0)
    }

    // Touch aiming (Super Scope) and touch mouse. Plain setters: called from the UI thread.
    fun setPointer(x: Int, y: Int, down: Boolean, buttons: Int) { if (coreReady) NativeBridge.nativeSetPointer(x, y, down, buttons) }
    fun addMouseMotion(dx: Int, dy: Int) { if (coreReady && (dx != 0 || dy != 0)) NativeBridge.nativeAddMouseMotion(dx, dy) }
    fun setMouseButtons(buttons: Int) { if (coreReady) NativeBridge.nativeSetMouseButtons(buttons) }

    /** Shows a short message over the game (snackbar). */
    fun notify(message: String) { _messages.tryEmit(message) }

    // ------------------------------------------------------------------ quick save --------

    /** Controller hotkey: save to slot 1 (the slot every edition has). */
    suspend fun quickSave() {
        if (running?.saveName == null) return
        saveState(1)
    }

    /** Controller hotkey: load slot 1, if there is one. */
    suspend fun quickLoad() = withContext(nativeLane) {
        val name = running?.saveName ?: return@withContext
        if (saveStates.slots(name).none { it.slot == 1 }) {
            _messages.tryEmit("Nothing in slot 1 yet. Hold the quick-save button first.")
            return@withContext
        }
        loadState(1)
    }

    // ------------------------------------------------------------------ play time ---------

    private fun startCounting() {
        if (runningSinceNanos == 0L) runningSinceNanos = System.nanoTime()
    }

    private fun stopCounting() {
        if (runningSinceNanos != 0L) {
            playedNanos += System.nanoTime() - runningSinceNanos
            runningSinceNanos = 0L
        }
    }

    private suspend fun reportPlayTime() {
        val id = currentGameId ?: return
        val seconds = playedNanos / 1_000_000_000L
        if (seconds > 0) {
            playedNanos -= seconds * 1_000_000_000L
            sessionSeconds += seconds
            runCatching { onPlayTime(id, seconds) }
        }
    }

    private companion object {
        /** Rewind history budget. Typical games: well over a minute of history at 30 snapshots/s. */
        const val REWIND_BUDGET_MB = 32
        /** Snapshot every 2nd frame (30 Hz): half the CPU cost, twice the history. */
        const val REWIND_SNAPSHOT_INTERVAL = 2
        val PRO_SHADERS = setOf(ShaderMode.CRT_SCANLINES, ShaderMode.LCD_GRID)
        /** Player 1 + players 2-5 on a multitap. */
        const val MAX_PLAYERS = 5
    }
}
