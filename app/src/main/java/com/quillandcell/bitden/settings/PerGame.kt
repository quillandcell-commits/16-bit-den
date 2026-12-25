package com.quillandcell.bitden.settings

import com.quillandcell.bitden.data.db.GameSettingsEntity
import com.quillandcell.bitden.emu.AspectMode
import com.quillandcell.bitden.emu.ShaderMode
import com.quillandcell.bitden.input.LayoutPair

/**
 * The settings a game can have its own value for ("Game settings"). Each one starts as
 * "Same as all games"; only the ones the player changes for a game are stored for it
 * (one nullable column each in game_settings). Everything else is always global.
 */
enum class GameKey {
    SHADER, ASPECT, INTEGER_SCALE, CROP_OVERSCAN, PICTURE_PORTRAIT, PICTURE_LANDSCAPE,
    FAST_FORWARD, AUTO_RESUME, RUN_AHEAD,
    TOUCH_THEME, TOUCH_LAYOUT,
}

/** Pure per-game rules (no Android, unit-tested in PerGameTest). */
object PerGame {

    /** The settings [row] has its own value for. */
    fun ownKeys(row: GameSettingsEntity?): Set<GameKey> {
        if (row == null) return emptySet()
        return buildSet {
            if (row.shader != null) add(GameKey.SHADER)
            if (row.aspectMode != null) add(GameKey.ASPECT)
            if (row.integerScale != null) add(GameKey.INTEGER_SCALE)
            if (row.cropOverscan != null) add(GameKey.CROP_OVERSCAN)
            if (row.picturePortrait != null) add(GameKey.PICTURE_PORTRAIT)
            if (row.pictureLandscape != null) add(GameKey.PICTURE_LANDSCAPE)
            if (row.fastForwardSpeed != null) add(GameKey.FAST_FORWARD)
            if (row.autoResume != null) add(GameKey.AUTO_RESUME)
            if (row.runAhead != null) add(GameKey.RUN_AHEAD)
            if (row.touchTheme != null) add(GameKey.TOUCH_THEME)
            if (row.controllerLayout != null) add(GameKey.TOUCH_LAYOUT)
        }
    }

    /** One game's settings: its own value where it has one, otherwise the global one. */
    fun resolve(global: GameSettings, row: GameSettingsEntity?): GameSettings {
        if (row == null) return global.copy(own = emptySet())
        return ownKeys(row).fold(global.copy(own = ownKeys(row))) { s, key -> withValue(s, key, ownValue(row, key) ?: valueOf(global, key)) }
    }

    /** The value [row] stores for [key], decoded (null = none, or unreadable). */
    fun ownValue(row: GameSettingsEntity, key: GameKey): Any? = when (key) {
        GameKey.SHADER -> row.shader?.let { n -> ShaderMode.entries.firstOrNull { it.name == n } }
        GameKey.ASPECT -> row.aspectMode?.let { n -> AspectMode.entries.firstOrNull { it.name == n } }
        GameKey.INTEGER_SCALE -> row.integerScale
        GameKey.CROP_OVERSCAN -> row.cropOverscan
        GameKey.PICTURE_PORTRAIT -> row.picturePortrait?.let { PicturePlacement.decode(it, PicturePlacement.PORTRAIT_DEFAULT) }
        GameKey.PICTURE_LANDSCAPE -> row.pictureLandscape?.let { PicturePlacement.decode(it, PicturePlacement.LANDSCAPE_DEFAULT) }
        GameKey.FAST_FORWARD -> row.fastForwardSpeed?.let { if (it == 2) 2 else 4 }
        GameKey.AUTO_RESUME -> row.autoResume
        GameKey.RUN_AHEAD -> row.runAhead
        GameKey.TOUCH_THEME -> row.touchTheme
        GameKey.TOUCH_LAYOUT -> row.controllerLayout?.let { LayoutPair.decode(it) }
    }

    /** Gives the game its own [value] for [key], or (null) goes back to the global one. */
    fun withOwn(row: GameSettingsEntity, key: GameKey, value: Any?): GameSettingsEntity = when (key) {
        GameKey.SHADER -> row.copy(shader = (value as ShaderMode?)?.name)
        GameKey.ASPECT -> row.copy(aspectMode = (value as AspectMode?)?.name)
        GameKey.INTEGER_SCALE -> row.copy(integerScale = value as Boolean?)
        GameKey.CROP_OVERSCAN -> row.copy(cropOverscan = value as Boolean?)
        GameKey.PICTURE_PORTRAIT -> row.copy(picturePortrait = (value as PicturePlacement?)?.encode())
        GameKey.PICTURE_LANDSCAPE -> row.copy(pictureLandscape = (value as PicturePlacement?)?.encode())
        GameKey.FAST_FORWARD -> row.copy(fastForwardSpeed = value as Int?)
        GameKey.AUTO_RESUME -> row.copy(autoResume = value as Boolean?)
        GameKey.RUN_AHEAD -> row.copy(runAhead = value as Boolean?)
        GameKey.TOUCH_THEME -> row.copy(touchTheme = value as String?)
        GameKey.TOUCH_LAYOUT -> row.copy(controllerLayout = (value as LayoutPair?)?.encode())
    }

    /** The current value of [key] in resolved settings. */
    fun valueOf(s: GameSettings, key: GameKey): Any = when (key) {
        GameKey.SHADER -> s.display.shader
        GameKey.ASPECT -> s.display.aspect
        GameKey.INTEGER_SCALE -> s.display.integerScale
        GameKey.CROP_OVERSCAN -> s.display.cropOverscan
        GameKey.PICTURE_PORTRAIT -> s.prefs.picturePortrait
        GameKey.PICTURE_LANDSCAPE -> s.prefs.pictureLandscape
        GameKey.FAST_FORWARD -> s.prefs.fastForwardSpeed
        GameKey.AUTO_RESUME -> s.prefs.autoResume
        GameKey.RUN_AHEAD -> s.display.runAhead
        GameKey.TOUCH_THEME -> s.prefs.touchTheme
        GameKey.TOUCH_LAYOUT -> s.layouts
    }

    /** [s] with [key] set to [value]. */
    fun withValue(s: GameSettings, key: GameKey, value: Any): GameSettings = when (key) {
        GameKey.SHADER -> s.copy(display = s.display.copy(shader = value as ShaderMode))
        GameKey.ASPECT -> s.copy(display = s.display.copy(aspect = value as AspectMode))
        GameKey.INTEGER_SCALE -> s.copy(display = s.display.copy(integerScale = value as Boolean))
        GameKey.CROP_OVERSCAN -> s.copy(display = s.display.copy(cropOverscan = value as Boolean))
        GameKey.PICTURE_PORTRAIT -> s.copy(prefs = s.prefs.copy(picturePortrait = value as PicturePlacement))
        GameKey.PICTURE_LANDSCAPE -> s.copy(prefs = s.prefs.copy(pictureLandscape = value as PicturePlacement))
        GameKey.FAST_FORWARD -> s.copy(prefs = s.prefs.copy(fastForwardSpeed = value as Int))
        GameKey.AUTO_RESUME -> s.copy(prefs = s.prefs.copy(autoResume = value as Boolean))
        GameKey.RUN_AHEAD -> s.copy(display = s.display.copy(runAhead = value as Boolean))
        GameKey.TOUCH_THEME -> s.copy(prefs = s.prefs.copy(touchTheme = value as String))
        GameKey.TOUCH_LAYOUT -> s.copy(layouts = value as LayoutPair)
    }

    /**
     * A change made while playing (Quick Menu, layout editor): the game's resolved settings went to
     * [changed]. Every setting the game has its own value for goes to that own value; everything
     * else goes to the global settings. Returns the new global settings and the new row (null if
     * the game has no row).
     */
    fun split(global: GameSettings, row: GameSettingsEntity?, changed: GameSettings): Pair<GameSettings, GameSettingsEntity?> {
        val own = ownKeys(row)
        val newGlobal = own.fold(changed.copy(own = emptySet())) { s, key -> withValue(s, key, valueOf(global, key)) }
        val newRow = row?.let { own.fold(it) { r, key -> withOwn(r, key, valueOf(changed, key)) } }
        return newGlobal to newRow
    }
}
