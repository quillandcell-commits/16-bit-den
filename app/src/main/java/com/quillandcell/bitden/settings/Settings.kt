package com.quillandcell.bitden.settings

import android.content.Context
import androidx.core.content.edit
import com.quillandcell.bitden.data.db.GameSettingsDao
import com.quillandcell.bitden.data.db.GameSettingsEntity
import com.quillandcell.bitden.emu.AspectMode
import com.quillandcell.bitden.emu.ShaderMode
import com.quillandcell.bitden.input.LayoutPair
import com.quillandcell.bitden.input.PortDevices

/**
 * Picture / emulation settings that can be set globally or per game.
 * Per-game values live in the game_settings table; global ones in SharedPreferences.
 */
data class DisplaySettings(
    val aspect: AspectMode = AspectMode.PIXEL_PERFECT_8_7,
    val integerScale: Boolean = true,
    val shader: ShaderMode = ShaderMode.SHARP_BILINEAR,
    /** Hide the empty 8-line borders above/below 224-line pictures. */
    val cropOverscan: Boolean = true,
    /** 1 frame of run-ahead: lower input lag, about twice the CPU. Off by default. */
    val runAhead: Boolean = false,
)

/** Global-only preferences (not per game). */
data class AppPreferences(
    val rewindEnabled: Boolean = true,
    /** Speed used by the fast-forward button / R2: 2 or 4. */
    val fastForwardSpeed: Int = 4,
    val haptics: Boolean = true,
    val diagonalAssist: Boolean = true,
    /** Keep showing touch controls even while a controller is connected. */
    val touchWithController: Boolean = false,
    /** Save state slot 0 whenever the game is left or sent to the background. */
    val autoSave: Boolean = true,
    /** Start games from that auto-save instead of from power-on. */
    val autoResume: Boolean = false,
    /** Touch L / R: tap to hold, tap again to let go (for games that need R held while playing). */
    val toggleShoulders: Boolean = false,
    /** SNES buttons (PadBits) that auto-fire while held, from touch or a controller. */
    val turboButtons: Int = 0,
    /** Colour style of the touch controls (TouchTheme name). */
    val touchTheme: String = "LAVENDER",
    val pictureLandscape: PicturePlacement = PicturePlacement.LANDSCAPE_DEFAULT,
    val picturePortrait: PicturePlacement = PicturePlacement.PORTRAIT_DEFAULT,
    /** Game volume, 0-100 %. */
    val volume: Int = 100,
    /** Extra audio buffering for Bluetooth headphones (a little more delay, no crackle). */
    val bluetoothAudio: Boolean = false,
) {
    fun picture(landscape: Boolean): PicturePlacement = if (landscape) pictureLandscape else picturePortrait
    fun withPicture(landscape: Boolean, p: PicturePlacement): AppPreferences =
        if (landscape) copy(pictureLandscape = p) else copy(picturePortrait = p)
}

/** Everything the emulator screen needs for one game, already resolved. */
data class GameSettings(
    val display: DisplaySettings,
    val layouts: LayoutPair,
    /** True if this game has its own settings (otherwise it follows the global defaults). */
    val perGame: Boolean,
)

/** SharedPreferences-backed global settings. */
class GlobalSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var display: DisplaySettings
        get() = DisplaySettings(
            aspect = enumOf(prefs.getString("aspect", null), AspectMode.PIXEL_PERFECT_8_7),
            integerScale = prefs.getBoolean("integer_scale", true),
            shader = enumOf(prefs.getString("shader", null), ShaderMode.SHARP_BILINEAR),
            cropOverscan = prefs.getBoolean("crop_overscan", true),
            runAhead = prefs.getBoolean("run_ahead", false),
        )
        set(v) = prefs.edit {
            putString("aspect", v.aspect.name)
            putBoolean("integer_scale", v.integerScale)
            putString("shader", v.shader.name)
            putBoolean("crop_overscan", v.cropOverscan)
            putBoolean("run_ahead", v.runAhead)
        }

    var app: AppPreferences
        get() = AppPreferences(
            rewindEnabled = prefs.getBoolean("rewind", true),
            fastForwardSpeed = prefs.getInt("ff_speed", 4).let { if (it == 2) 2 else 4 },
            haptics = prefs.getBoolean("haptics", true),
            diagonalAssist = prefs.getBoolean("diagonal_assist", true),
            touchWithController = prefs.getBoolean("touch_with_controller", false),
            autoSave = prefs.getBoolean("auto_save", true),
            autoResume = prefs.getBoolean("auto_resume", false),
            toggleShoulders = prefs.getBoolean("toggle_shoulders", false),
            turboButtons = prefs.getInt("turbo_buttons", 0),
            touchTheme = prefs.getString("touch_theme", null) ?: "LAVENDER",
            pictureLandscape = PicturePlacement.decode(prefs.getString("picture_landscape", null), PicturePlacement.LANDSCAPE_DEFAULT),
            picturePortrait = PicturePlacement.decode(prefs.getString("picture_portrait", null), PicturePlacement.PORTRAIT_DEFAULT),
            volume = prefs.getInt("volume", 100).coerceIn(0, 100),
            bluetoothAudio = prefs.getBoolean("bluetooth_audio", false),
        )
        set(v) = prefs.edit {
            putBoolean("rewind", v.rewindEnabled)
            putInt("ff_speed", v.fastForwardSpeed)
            putBoolean("haptics", v.haptics)
            putBoolean("diagonal_assist", v.diagonalAssist)
            putBoolean("touch_with_controller", v.touchWithController)
            putBoolean("auto_save", v.autoSave)
            putBoolean("auto_resume", v.autoResume)
            putBoolean("toggle_shoulders", v.toggleShoulders)
            putInt("turbo_buttons", v.turboButtons)
            putString("touch_theme", v.touchTheme)
            putString("picture_landscape", v.pictureLandscape.encode())
            putString("picture_portrait", v.picturePortrait.encode())
            putInt("volume", v.volume)
            putBoolean("bluetooth_audio", v.bluetoothAudio)
        }

    /** The first-run "how it works" cards have been seen (or skipped). */
    var welcomeSeen: Boolean
        get() = prefs.getBoolean("welcome_seen", false)
        set(v) = prefs.edit { putBoolean("welcome_seen", v) }

    /** "Download cover art" (libretro-thumbnails box art). Default on, asked once at first launch. */
    var coverDownload: Boolean
        get() = prefs.getBoolean("cover_download", true)
        set(v) = prefs.edit { putBoolean("cover_download", v) }

    /** The one-time "Download cover art for your games?" question has been answered. */
    var coverPromptAnswered: Boolean
        get() = prefs.getBoolean("cover_prompt_answered", false)
        set(v) = prefs.edit { putBoolean("cover_prompt_answered", v) }

    /** Library view: "GRID" or "LIST" (remembered). */
    var libraryView: String
        get() = prefs.getString("library_view", null) ?: "GRID"
        set(v) = prefs.edit { putString("library_view", v) }

    /** Library sort order (LibrarySort name, remembered). */
    var librarySort: String
        get() = prefs.getString("library_sort", null) ?: "TITLE"
        set(v) = prefs.edit { putString("library_sort", v) }

    /** Den family: files for sister apps found by the last full scan ("pkg=n;..."). */
    var familyFound: String
        get() = prefs.getString("family_found", "") ?: ""
        set(v) = prefs.edit { putString("family_found", v) }

    /** Den family: "found games for X" notes the player closed. */
    var familyDismissed: Set<String>
        get() = prefs.getStringSet("family_dismissed", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit { putStringSet("family_dismissed", v) }

    var layouts: LayoutPair
        get() = LayoutPair.decode(prefs.getString("touch_layout", null))
        set(v) = prefs.edit { putString("touch_layout", v.encode()) }

    /** Per-controller button mappings, keyed by InputDevice.descriptor. */
    fun controllerMapping(descriptor: String): String? = prefs.getString("pad_$descriptor", null)
    fun setControllerMapping(descriptor: String, encoded: String?) =
        prefs.edit { if (encoded == null) remove("pad_$descriptor") else putString("pad_$descriptor", encoded) }

    /** Folder (SAF tree URI) that battery saves are mirrored to, or null. */
    var syncFolder: String?
        get() = prefs.getString("sync_folder", null)
        set(v) = prefs.edit { if (v == null) remove("sync_folder") else putString("sync_folder", v) }

    /** What's plugged into the two controller ports for one game (keyed by its save name). */
    fun portDevices(saveName: String): PortDevices = PortDevices.decode(prefs.getString("ports_$saveName", null))
    fun setPortDevices(saveName: String, devices: PortDevices) =
        prefs.edit { if (devices == PortDevices.DEFAULT) remove("ports_$saveName") else putString("ports_$saveName", devices.encode()) }

    private inline fun <reified T : Enum<T>> enumOf(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default
}

/** Resolves and stores settings: per-game override when present, otherwise global. */
class SettingsRepository(val global: GlobalSettings, private val gameSettings: GameSettingsDao) {

    suspend fun forGame(gameId: Long?): GameSettings {
        val global = global.display
        val row = gameId?.let { gameSettings.get(it) }
        if (row == null) return GameSettings(global, this.global.layouts, perGame = false)
        return GameSettings(
            display = DisplaySettings(
                aspect = row.aspectMode?.let { n -> AspectMode.entries.firstOrNull { it.name == n } } ?: global.aspect,
                integerScale = row.integerScale ?: global.integerScale,
                shader = row.shader?.let { n -> ShaderMode.entries.firstOrNull { it.name == n } } ?: global.shader,
                cropOverscan = row.cropOverscan ?: global.cropOverscan,
                runAhead = row.runAhead ?: global.runAhead,
            ),
            layouts = row.controllerLayout?.let { LayoutPair.decode(it) } ?: this.global.layouts,
            perGame = true,
        )
    }

    /** Saves to the game's own settings if it has them, otherwise to the global defaults. */
    suspend fun save(gameId: Long?, settings: GameSettings) {
        if (gameId != null && settings.perGame) {
            gameSettings.upsert(settings.toEntity(gameId))
        } else {
            global.display = settings.display
            global.layouts = settings.layouts
        }
    }

    /** Turns "custom settings for this game" on (copying the current values) or off. */
    suspend fun setPerGame(gameId: Long, enabled: Boolean, current: GameSettings): GameSettings =
        if (enabled) {
            val s = current.copy(perGame = true)
            gameSettings.upsert(s.toEntity(gameId))
            s
        } else {
            gameSettings.delete(gameId)
            GameSettings(global.display, global.layouts, perGame = false)
        }

    private fun GameSettings.toEntity(gameId: Long) = GameSettingsEntity(
        gameId = gameId,
        aspectMode = display.aspect.name,
        integerScale = display.integerScale,
        shader = display.shader.name,
        controllerLayout = layouts.encode(),
        cropOverscan = display.cropOverscan,
        runAhead = display.runAhead,
    )
}
