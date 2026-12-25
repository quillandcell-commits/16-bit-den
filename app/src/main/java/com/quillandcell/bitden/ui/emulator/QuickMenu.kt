package com.quillandcell.bitden.ui.emulator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.emu.AspectMode
import com.quillandcell.bitden.emu.EmulatorState
import com.quillandcell.bitden.emu.ShaderMode
import com.quillandcell.bitden.input.Controller
import com.quillandcell.bitden.input.PadBits
import com.quillandcell.bitden.input.PortDevice
import com.quillandcell.bitden.settings.PicturePlacement
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Things the Quick Menu can ask for. */
class QuickMenuActions(
    val onResume: () -> Unit,
    val onReset: () -> Unit,
    val onQuit: () -> Unit,
    val onEditLayout: () -> Unit,
    val onControllerSetup: () -> Unit,
    val onSaveStates: () -> Unit,
    val onCheats: () -> Unit,
    val onUseFrameAsCover: () -> Unit,
    /** "Game settings": this game's own picture, play and control choices. */
    val onGameSettings: () -> Unit,
    /** A locked Pro feature was tapped: show what Pro includes. */
    val onUpgrade: () -> Unit,
)

/**
 * Quick Menu (corner ☰ button, Back, or Home / L3+R3 / Select+Start on a controller).
 * The game is paused while it's open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickMenu(
    state: EmulatorState.Running,
    controllers: List<Controller>,
    vm: com.quillandcell.bitden.ui.DenViewModel,
    actions: QuickMenuActions,
    /** Which way the phone is held: picture size/position are kept separately for each. */
    landscape: Boolean,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val d = state.display
    val p = state.prefs

    ModalBottomSheet(onDismissRequest = actions.onResume, sheetState = sheetState) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(state.title, style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = actions.onResume) { Text("Resume") }
                FilledTonalButton(onClick = actions.onReset) { Text("Reset") }
                OutlinedButton(onClick = actions.onQuit) { Text("Quit game") }
            }

            // ------------------------------------------------------------ saves & cheats
            if (state.saveName != null) {
                Section("Saves")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = actions.onSaveStates) { Text("Save states") }
                    if (state.gameId != null) {
                        FilledTonalButton(onClick = if (state.canUseCheats) actions.onCheats else actions.onUpgrade) {
                            Text(if (state.canUseCheats) "Cheats" else "Cheats (Pro)")
                        }
                    }
                }
                if (state.gameId != null) {
                    OutlinedButton(onClick = actions.onUseFrameAsCover) { Text("Use this picture as the game's cover") }
                }
                SettingSwitch(
                    "Auto-save when leaving",
                    "Keeps your exact spot (auto-save slot) whenever you quit or switch apps",
                    p.autoSave,
                ) { on -> vm.updatePrefs { it.copy(autoSave = on) } }
                SettingSwitch(
                    "Auto-resume",
                    "Start games from the auto-save instead of the title screen",
                    p.autoResume,
                ) { on -> vm.updatePrefs { it.copy(autoResume = on) } }
            }

            // ------------------------------------------------------------ play
            Section("Play")
            if (!state.canFastForward || !state.canRewind) {
                OutlinedButton(onClick = actions.onUpgrade) { Text("Rewind & fast-forward (Pro)") }
            }
            if (state.canFastForward) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Fast-forward speed", modifier = Modifier.weight(1f))
                    listOf(2, 4).forEach { speed ->
                        FilterChip(
                            selected = p.fastForwardSpeed == speed,
                            onClick = { vm.updatePrefs { it.copy(fastForwardSpeed = speed) } },
                            label = { Text("${speed}x") },
                        )
                    }
                }
            }
            if (state.canRewind) {
                SettingSwitch(
                    "Rewind",
                    "Hold ⏪ (or L2) to go back in time. Your in-game saves are never rewound.",
                    p.rewindEnabled,
                ) { on -> vm.updatePrefs { it.copy(rewindEnabled = on) } }
            }

            // ------------------------------------------------------------ picture
            Section("Picture")
            ShaderMode.entries.forEach { mode ->
                val locked = mode in setOf(ShaderMode.CRT_SCANLINES, ShaderMode.LCD_GRID) && !state.canUseShaderPack
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(
                            selected = d.shader == mode,
                            onClick = { if (locked) actions.onUpgrade() else vm.updateDisplay { it.copy(shader = mode) } },
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = d.shader == mode, onClick = null, enabled = !locked)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(mode.label + if (locked) "  (Pro)" else "", style = MaterialTheme.typography.bodyLarge)
                        Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AspectMode.entries.forEach { mode ->
                    FilterChip(selected = d.aspect == mode, onClick = { vm.updateDisplay { it.copy(aspect = mode) } }, label = { Text(mode.label) })
                }
            }
            if (d.aspect == AspectMode.STRETCH) {
                Text(
                    "Fills the whole screen in landscape. Pixels get stretched, so circles look a little wide.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingSwitch(
                "Integer scaling",
                if (d.aspect == AspectMode.STRETCH) "Not used with Stretch to fill" else "Every console pixel the same size (may leave black borders)",
                d.integerScale,
            ) { on ->
                vm.updateDisplay { it.copy(integerScale = on) }
            }
            val placement = p.picture(landscape)
            val where = if (landscape) "landscape" else "portrait"
            Text("Picture size ($where): ${placement.sizePercent}%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = placement.sizePercent.toFloat(),
                onValueChange = { v ->
                    val size = (v / 5f).roundToInt() * 5
                    vm.updatePrefs { it.withPicture(landscape, it.picture(landscape).copy(sizePercent = size.coerceIn(50, 100))) }
                },
                valueRange = 50f..100f,
                steps = 9,
            )
            Text("Picture position ($where)", style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Top", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = placement.position,
                    onValueChange = { v -> vm.updatePrefs { it.withPicture(landscape, it.picture(landscape).copy(position = v)) } },
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text("Bottom", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Moves the picture up or down when it doesn't fill the screen. Handy with clip-on controllers and foldables.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val defaults = if (landscape) PicturePlacement.LANDSCAPE_DEFAULT else PicturePlacement.PORTRAIT_DEFAULT
            if (placement != defaults) {
                TextButton(onClick = { vm.updatePrefs { it.withPicture(landscape, defaults) } }) { Text("Reset size and position") }
            }
            SettingSwitch("Crop overscan", "Hide the empty strips above and below the picture", d.cropOverscan) { on ->
                vm.updateDisplay { it.copy(cropOverscan = on) }
            }

            // ------------------------------------------------------------ sound
            Section("Sound")
            Text("Game volume: ${p.volume}%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = p.volume.toFloat(),
                onValueChange = { v -> vm.updatePrefs { it.copy(volume = v.roundToInt().coerceIn(0, 100)) } },
                valueRange = 0f..100f,
            )
            SettingSwitch(
                "Bluetooth headphones",
                "Buffers a little more sound so wireless audio doesn't crackle or skip. Adds a few hundredths of a second of delay.",
                p.bluetoothAudio,
            ) { on -> vm.updatePrefs { it.copy(bluetoothAudio = on) } }

            // ------------------------------------------------------------ controls
            Section("Controls")
            if (state.gameId != null) {
                Column(Modifier.fillMaxWidth().clickable(onClick = actions.onGameSettings).padding(vertical = 4.dp)) {
                    Text("Game settings", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        ownSettingsNote(state.settings.own.size) ?: "Picture, speed and controls just for this game",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.settings.perGame) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = actions.onEditLayout) { Text("Edit touch layout") }
                FilledTonalButton(onClick = actions.onControllerSetup) { Text("Controller buttons") }
            }
            SettingSwitch(
                "Touch controls with a controller",
                if (controllers.isEmpty()) "No controller connected" else "Connected: ${controllers.joinToString { it.name }}",
                p.touchWithController,
            ) { on -> vm.updatePrefs { it.copy(touchWithController = on) } }
            SettingSwitch("Diagonal assist", "Makes D-pad diagonals easier to hit", p.diagonalAssist) { on ->
                vm.updatePrefs { it.copy(diagonalAssist = on) }
            }
            SettingSwitch(
                "Toggle L / R",
                "Touch L or R once to hold it, again to let go. Handy when a game needs a shoulder button held.",
                p.toggleShoulders,
            ) { on -> vm.updatePrefs { it.copy(toggleShoulders = on) } }
            Text("Turbo (auto-fire while held)", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TURBO_BUTTONS.forEach { (label, bit) ->
                    val on = p.turboButtons and bit != 0
                    FilterChip(
                        selected = on,
                        onClick = { vm.updatePrefs { it.copy(turboButtons = it.turboButtons xor bit) } },
                        label = { Text(label) },
                    )
                }
            }
            Text("Touch control style", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TouchTheme.entries.forEach { t ->
                    FilterChip(
                        selected = TouchTheme.of(p.touchTheme) == t,
                        onClick = { vm.updatePrefs { it.copy(touchTheme = t.name) } },
                        label = { Text(t.label) },
                    )
                }
            }
            val pads = controllers.distinctBy { it.descriptor }
            if (pads.size >= 2 && state.ports.players >= 2) {
                val swap by vm.swapPlayers.collectAsStateWithLifecycle()
                val (p1, p2) = if (swap) pads[1] to pads[0] else pads[0] to pads[1]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Player 1: ${p1.name}", style = MaterialTheme.typography.bodyLarge)
                        Text("Player 2: ${p2.name}", style = MaterialTheme.typography.bodyLarge)
                    }
                    OutlinedButton(onClick = { vm.setSwapPlayers(!swap) }) { Text("Swap") }
                }
            }
            if (controllers.isNotEmpty()) {
                Text(
                    "Controller (default buttons): hold R3 (right stick click) ½ s to quick save to slot 1, hold L3 to load it. " +
                        "L2 rewinds, R2 fast-forwards. Change any of these under Controller buttons.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingSwitch("Vibration", "A light tick when you press a touch button", p.haptics) { on ->
                vm.updatePrefs { it.copy(haptics = on) }
            }

            // ------------------------------------------------------------ plugged in
            if (state.saveName != null) {
                Section("Plugged in (this game)")
                Text(
                    "Most games use controllers. Pick the multitap for 3–5 player games, the light gun for light-gun " +
                        "games (touch the picture to aim and fire), or the mouse for mouse games (slide on the picture, tap to click).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PortRow("Port 1", PortDevice.entries.filter { it.inPort1 }, state.ports.port1) { d -> vm.setPortDevices(state.ports.copy(port1 = d)) }
                PortRow("Port 2", PortDevice.entries.filter { it.inPort2 }, state.ports.port2) { d -> vm.setPortDevices(state.ports.copy(port2 = d)) }
            }

            // ------------------------------------------------------------ advanced
            Section("Advanced")
            SettingSwitch(
                "Run-ahead (1 frame)",
                "Cuts one frame of input lag. Uses about twice the battery and CPU.",
                d.runAhead,
            ) { on -> vm.updateDisplay { it.copy(runAhead = on) } }
        }
    }
}

@Composable
private fun PortRow(label: String, options: List<PortDevice>, selected: PortDevice, onPick: (PortDevice) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodyLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { d -> FilterChip(selected = d == selected, onClick = { onPick(d) }, label = { Text(d.label) }) }
    }
}

private val TURBO_BUTTONS = listOf(
    "A" to PadBits.A, "B" to PadBits.B, "X" to PadBits.X, "Y" to PadBits.Y, "L" to PadBits.L, "R" to PadBits.R,
)

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 6.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
