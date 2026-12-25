package com.quillandcell.bitden.settings

import com.quillandcell.bitden.data.db.GameSettingsEntity
import com.quillandcell.bitden.emu.AspectMode
import com.quillandcell.bitden.emu.ShaderMode
import com.quillandcell.bitden.input.LayoutPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerGameTest {
    private val global = GameSettings(DisplaySettings(), LayoutPair.DEFAULT, AppPreferences())

    @Test
    fun noRowMeansSameAsAllGames() {
        val s = PerGame.resolve(global, null)
        assertEquals(global, s)
        assertTrue(s.own.isEmpty())
    }

    @Test
    fun ownValuesWinAndTheRestFollowsGlobal() {
        val row = GameSettingsEntity(gameId = 7, shader = "CRT_SCANLINES", fastForwardSpeed = 2, autoResume = true)
        val s = PerGame.resolve(global.copy(display = global.display.copy(aspect = AspectMode.CRT_4_3)), row)
        assertEquals(ShaderMode.CRT_SCANLINES, s.display.shader)
        assertEquals(2, s.prefs.fastForwardSpeed)
        assertEquals(true, s.prefs.autoResume)
        assertEquals(AspectMode.CRT_4_3, s.display.aspect) // not its own: global
        assertEquals(setOf(GameKey.SHADER, GameKey.FAST_FORWARD, GameKey.AUTO_RESUME), s.own)
    }

    @Test
    fun everyKeyRoundTrips() {
        val values = mapOf<GameKey, Any>(
            GameKey.SHADER to ShaderMode.LCD_GRID, GameKey.ASPECT to AspectMode.STRETCH,
            GameKey.INTEGER_SCALE to false, GameKey.CROP_OVERSCAN to false,
            GameKey.PICTURE_PORTRAIT to PicturePlacement(70, 0.25f), GameKey.PICTURE_LANDSCAPE to PicturePlacement(80, 1f),
            GameKey.FAST_FORWARD to 2, GameKey.AUTO_RESUME to true, GameKey.RUN_AHEAD to true,
            GameKey.TOUCH_THEME to "SUNSET",
            GameKey.TOUCH_LAYOUT to LayoutPair.DEFAULT,
        )
        assertEquals(GameKey.entries.toSet(), values.keys)
        var row = GameSettingsEntity(gameId = 1)
        values.forEach { (k, v) -> row = PerGame.withOwn(row, k, v) }
        val s = PerGame.resolve(global, row)
        assertEquals(GameKey.entries.toSet(), s.own)
        values.forEach { (k, v) -> assertEquals(k.name, v, PerGame.valueOf(s, k)) }
        values.keys.forEach { k -> row = PerGame.withOwn(row, k, null) }
        assertTrue(PerGame.ownKeys(row).isEmpty())
    }

    @Test
    fun inGameChangeUpdatesTheGamesOwnValue() {
        val row = GameSettingsEntity(gameId = 3, shader = "PIXEL")
        val resolved = PerGame.resolve(global, row)
        val changed = resolved.copy(display = resolved.display.copy(shader = ShaderMode.LCD_GRID))
        val (newGlobal, newRow) = PerGame.split(global, row, changed)
        assertEquals("LCD_GRID", newRow!!.shader)
        assertEquals(global.display.shader, newGlobal.display.shader) // global untouched
    }

    @Test
    fun inGameChangeWithoutOwnValueChangesGlobal() {
        val row = GameSettingsEntity(gameId = 3, shader = "PIXEL")
        val resolved = PerGame.resolve(global, row)
        val changed = resolved.copy(
            display = resolved.display.copy(aspect = AspectMode.CRT_4_3),
            prefs = resolved.prefs.copy(haptics = false, fastForwardSpeed = 2),
        )
        val (newGlobal, newRow) = PerGame.split(global, row, changed)
        assertEquals(AspectMode.CRT_4_3, newGlobal.display.aspect)
        assertEquals(false, newGlobal.prefs.haptics)
        assertEquals(2, newGlobal.prefs.fastForwardSpeed)
        assertEquals(ShaderMode.SHARP_BILINEAR, newGlobal.display.shader) // the game's own PIXEL stays out of global
        assertEquals(row, newRow)
        assertNull(newRow!!.aspectMode)
    }

    @Test
    fun gameWithoutRowAlwaysWritesGlobal() {
        val changed = global.copy(prefs = global.prefs.copy(touchTheme = "MIDNIGHT"))
        val (newGlobal, newRow) = PerGame.split(global, null, changed)
        assertEquals("MIDNIGHT", newGlobal.prefs.touchTheme)
        assertNull(newRow)
    }
}
