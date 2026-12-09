package com.quillandcell.bitden.ui.emulator

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import com.quillandcell.bitden.ui.launchSafely
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.bitden.data.db.CheatEntity
import com.quillandcell.bitden.data.db.CheatFormat
import com.quillandcell.bitden.ui.DenViewModel
import kotlinx.coroutines.launch

/** Game Genie / Pro Action Replay codes for the running game. Changes apply immediately. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheatsSheet(gameId: Long, vm: DenViewModel, onClose: () -> Unit) {
    val cheats by remember(gameId) { vm.cheats(gameId) }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<CheatEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importCheats(gameId, it) }
    }

    fun openEditor(cheat: CheatEntity?) {
        editing = cheat
        description = cheat?.description ?: ""
        code = cheat?.code ?: ""
        error = null
        adding = true
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Cheats", style = MaterialTheme.typography.titleLarge)
            if (adding) {
                OutlinedTextField(
                    value = description, onValueChange = { description = it },
                    label = { Text("Name (e.g. Infinite lives)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = code, onValueChange = { code = it; error = null },
                    label = { Text("Code(s)") },
                    supportingText = { Text(error ?: "Game Genie DD32-6DAD or Pro Action Replay 7E0DBE04. Several: one per line or joined with +") },
                    isError = error != null, minLines = 2, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch {
                            error = vm.saveCheat(gameId, editing, description, code)
                            if (error == null) adding = false
                        }
                    }) { Text("Save") }
                    TextButton(onClick = { adding = false }) { Text("Cancel") }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { openEditor(null) }) { Text("Add a cheat") }
                    OutlinedButton(onClick = { importPicker.launchSafely(arrayOf("*/*"), context) }) { Text("Import .cht file") }
                }
            }
            HorizontalDivider()
            if (cheats.isEmpty()) {
                Text(
                    "No cheats yet. Codes you add are saved for this game and switched on right away.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(cheats, key = { it.id }) { cheat ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(cheat.description, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${cheat.code.replace('\n', ' ')} · ${formatLabel(cheat.format)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { openEditor(cheat) }) { Text("Edit") }
                        TextButton(onClick = { vm.deleteCheat(cheat) }) { Text("Delete") }
                        Switch(checked = cheat.enabled, onCheckedChange = { vm.setCheatEnabled(cheat, it) })
                    }
                }
            }
        }
    }
}

private fun formatLabel(f: CheatFormat) = when (f) {
    CheatFormat.GAME_GENIE -> "Game Genie"
    CheatFormat.PRO_ACTION_REPLAY -> "Pro Action Replay"
    CheatFormat.RAW -> "Raw / mixed"
}
