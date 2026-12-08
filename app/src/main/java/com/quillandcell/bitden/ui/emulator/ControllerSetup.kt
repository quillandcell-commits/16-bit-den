package com.quillandcell.bitden.ui.emulator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.quillandcell.bitden.input.Controller
import com.quillandcell.bitden.input.ControllerManager
import com.quillandcell.bitden.input.PadAction
import com.quillandcell.bitden.ui.DenViewModel

/** Remap every SNES button and hotkey, separately for each controller. */
@Composable
fun ControllerSetup(controllers: List<Controller>, vm: DenViewModel, onClose: () -> Unit) {
    var selected by remember { mutableStateOf(controllers.firstOrNull()) }
    var waitingFor by remember { mutableStateOf<PadAction?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    DisposableEffect(Unit) { onDispose { vm.cancelCapture() } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // A dialog is its own window: controller keys arrive here, not at MainActivity, so
        // hand them to the capture first.
        Surface(
            Modifier
                .fillMaxSize()
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { vm.tryCapture(it.nativeKeyEvent) },
            color = MaterialTheme.colorScheme.surface,
        ) {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Controller buttons", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Done") }
                }
                val controller = selected?.takeIf { s -> controllers.any { it.descriptor == s.descriptor } } ?: controllers.firstOrNull()
                if (controller == null) {
                    Text("Connect a Bluetooth or USB controller, then come back here. Touch controls hide automatically while one is connected.")
                    return@Column
                }
                if (controllers.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        controllers.forEach { c ->
                            FilterChip(selected = c.descriptor == controller.descriptor, onClick = { selected = c }, label = { Text(c.name) })
                        }
                    }
                } else {
                    Text(controller.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Tap an action, then press the controller button you want for it.", style = MaterialTheme.typography.bodySmall)
                waitingFor?.let { action ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Press the controller button for “${action.label}”…", modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.cancelCapture(); waitingFor = null }) { Text("Cancel") }
                        }
                    }
                }

                val mapping = remember(controller, refresh) { vm.mappingFor(controller) }
                LazyColumn(Modifier.weight(1f)) {
                    items(PadAction.entries) { action ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                waitingFor = action
                                vm.captureBinding(action) {
                                    waitingFor = null
                                    refresh++
                                }
                            }.padding(vertical = 12.dp),
                        ) {
                            Text(action.label, modifier = Modifier.weight(1f))
                            val keys = mapping.keysFor(action)
                            Text(
                                if (keys.isEmpty()) "—" else keys.joinToString { ControllerManager.keyName(it) },
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HorizontalDivider()
                    }
                }
                TextButton(onClick = { vm.resetMapping(controller); refresh++ }) { Text("Reset to defaults") }
            }
        }
    }

}
