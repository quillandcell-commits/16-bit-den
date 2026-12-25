package com.quillandcell.bitden.ui.emulator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.emu.AspectMode
import com.quillandcell.bitden.emu.ShaderMode
import com.quillandcell.bitden.input.LayoutPair
import com.quillandcell.bitden.settings.GameKey
import com.quillandcell.bitden.settings.GameSettings
import com.quillandcell.bitden.settings.PerGame
import com.quillandcell.bitden.settings.PicturePlacement
import com.quillandcell.bitden.ui.GameSettingsView

/** "N settings just for this game", or null when the game follows the all-games settings. */
fun ownSettingsNote(count: Int): String? =
    if (count <= 0) null else "$count setting${if (count == 1) "" else "s"} just for this game"

/**
 * "Game settings": one game's own picture, play and control choices. Each one starts as
 * "Same as all games: X"; only the ones the player changes are stored for the game.
 * Opened from the library (long-press a game) or from the in-game Quick Menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameSettingsSheet(
    view: GameSettingsView,
    onSet: (GameKey, Any?) -> Unit,
    onClearAll: () -> Unit,
    onClose: () -> Unit,
) {
    var picking by remember { mutableStateOf<GameKey?>(null) }
    val s = view.settings
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Game settings", style = MaterialTheme.typography.titleLarge)
            Text(
                "${view.title} · changes here apply to this game only",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SECTIONS.forEach { (title, keys) ->
                HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 2.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                keys.forEach { key ->
                    val def = defOf(key)
                    val own = key in s.own
                    val value = def.label(PerGame.valueOf(s, key))
                    SettingRow(def.title, if (own) "This game: $value" else "Same as all games: $value", own) { picking = key }
                }
            }
            val count = s.own.size
            if (count > 0) {
                HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 2.dp))
                Column(Modifier.fillMaxWidth().clickable { onClearAll() }.padding(vertical = 10.dp)) {
                    Text("Use all-games settings", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                    Text(
                        "Clears this game's $count own setting${if (count == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    picking?.let { key ->
        ChoiceDialog(view, key, onPick = { value -> picking = null; onSet(key, value) }, onDismiss = { picking = null })
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, own: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = if (own) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The choice list for one setting; its first entry is "Same as all games (X)". */
@Composable
private fun ChoiceDialog(view: GameSettingsView, key: GameKey, onPick: (Any?) -> Unit, onDismiss: () -> Unit) {
    val def = defOf(key)
    val own = key in view.settings.own
    val current = PerGame.valueOf(view.settings, key)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(def.title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                ChoiceRow("Same as all games (${def.label(PerGame.valueOf(view.global, key))})", selected = !own, enabled = true) { onPick(null) }
                def.choices(view.settings, view.canUseShaderPack).forEach { c ->
                    ChoiceRow(c.label, selected = own && def.same(c.value, current), enabled = c.enabled) { onPick(c.value) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 12.dp),
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private class Choice(val label: String, val value: Any, val enabled: Boolean = true)

private class Def(
    val title: String,
    val label: (Any) -> String,
    val choices: (current: GameSettings, canUseShaderPack: Boolean) -> List<Choice>,
    /** Whether a choice is the value in use (pictures compare by size only). */
    val same: (Any, Any) -> Boolean = { a, b -> a == b },
)

private val SECTIONS = listOf(
    "Picture" to listOf(
        GameKey.SHADER, GameKey.ASPECT, GameKey.INTEGER_SCALE, GameKey.CROP_OVERSCAN,
        GameKey.PICTURE_PORTRAIT, GameKey.PICTURE_LANDSCAPE,
    ),
    "Play" to listOf(GameKey.FAST_FORWARD, GameKey.AUTO_RESUME, GameKey.RUN_AHEAD),
    "Controls" to listOf(GameKey.TOUCH_THEME, GameKey.TOUCH_LAYOUT),
)

private fun onOff(v: Any) = if (v == true) "On" else "Off"
private val ON_OFF: (GameSettings, Boolean) -> List<Choice> = { _, _ -> listOf(Choice("On", true), Choice("Off", false)) }
private val PRO_SHADERS = setOf(ShaderMode.CRT_SCANLINES, ShaderMode.LCD_GRID)

private fun pictureDef(title: String, landscape: Boolean) = Def(
    title,
    label = { "${(it as PicturePlacement).sizePercent}%" },
    choices = { s, _ ->
        // Keeps the picture's position; the Quick Menu sliders fine-tune both.
        val position = s.prefs.picture(landscape).position
        (100 downTo 50 step 10).map { Choice("$it%", PicturePlacement(it, position)) }
    },
    same = { a, b -> (a as PicturePlacement).sizePercent == (b as PicturePlacement).sizePercent },
)

private fun defOf(key: GameKey): Def = when (key) {
    GameKey.SHADER -> Def(
        "Picture filter",
        label = { (it as ShaderMode).label },
        choices = { _, pro ->
            ShaderMode.entries.map { m ->
                val locked = m in PRO_SHADERS && !pro
                Choice(m.label + if (locked) " (Pro)" else "", m, enabled = !locked)
            }
        },
    )
    GameKey.ASPECT -> Def("Aspect ratio", label = { (it as AspectMode).label }, choices = { _, _ -> AspectMode.entries.map { Choice(it.label, it) } })
    GameKey.INTEGER_SCALE -> Def("Integer scaling", ::onOff, ON_OFF)
    GameKey.CROP_OVERSCAN -> Def("Crop overscan", ::onOff, ON_OFF)
    GameKey.PICTURE_PORTRAIT -> pictureDef("Picture size, held upright", landscape = false)
    GameKey.PICTURE_LANDSCAPE -> pictureDef("Picture size, held sideways", landscape = true)
    GameKey.FAST_FORWARD -> Def("Fast-forward speed", label = { "${it}x" }, choices = { _, _ -> listOf(Choice("2x", 2), Choice("4x", 4)) })
    GameKey.AUTO_RESUME -> Def("Auto-resume", ::onOff, ON_OFF)
    GameKey.RUN_AHEAD -> Def("Run-ahead (1 frame)", ::onOff, ON_OFF)
    GameKey.TOUCH_THEME -> Def(
        "Touch control style",
        label = { TouchTheme.of(it as String).label },
        choices = { _, _ -> TouchTheme.entries.map { Choice(it.label, it.name) } },
    )
    GameKey.TOUCH_LAYOUT -> Def(
        "Touch layout",
        label = { if (it == LayoutPair.DEFAULT) "Standard" else "Customized" },
        // A game's own layout starts as a copy of the current one; "Edit touch layout" in game changes it.
        choices = { s, _ -> listOf(Choice("This game's own layout (edit it in game)", s.layouts)) },
        same = { _, _ -> true },
    )
}
