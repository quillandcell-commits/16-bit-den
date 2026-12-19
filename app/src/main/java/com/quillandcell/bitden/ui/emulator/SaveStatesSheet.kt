package com.quillandcell.bitden.ui.emulator

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.emu.EmulatorState
import com.quillandcell.bitden.saves.SaveSlot
import com.quillandcell.bitden.ui.DenViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * Save states with thumbnails. Free: slot 1 (+ the automatic slot). Pro: as many as you like.
 * Loading a state never overwrites your in-game battery save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveStatesSheet(state: EmulatorState.Running, vm: DenViewModel, onClose: () -> Unit, onUpgrade: () -> Unit) {
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val slots by produceState(emptyList<SaveSlot>(), version) { value = vm.saveSlots() }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Save states", style = MaterialTheme.typography.titleLarge)
            Button(onClick = {
                scope.launch {
                    vm.saveState(if (state.canUseUnlimitedStates) null else 1).join()
                    version++
                }
            }) {
                Text(if (state.canUseUnlimitedStates) "Save to a new slot" else "Save to slot 1")
            }
            if (!state.canUseUnlimitedStates) {
                TextButton(onClick = onUpgrade) { Text("Want more slots? Pro unlocks unlimited save states") }
            }
            if (slots.isEmpty()) {
                Text("No save states yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 520.dp),
            ) {
                items(slots, key = { it.slot }) { slot ->
                    SlotCard(
                        slot = slot,
                        onLoad = { scope.launch { vm.loadState(slot.slot).join(); onClose() } },
                        onOverwrite = if (!slot.isAuto) {
                            { scope.launch { vm.saveState(slot.slot).join(); version++ } }
                        } else null,
                        onDelete = { scope.launch { vm.deleteState(slot.slot); version++ } },
                    )
                }
            }
        }
    }
}

@Composable
private fun SlotCard(slot: SaveSlot, onLoad: () -> Unit, onOverwrite: (() -> Unit)?, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val thumb by produceState<ImageBitmap?>(null, slot.thumbnail, slot.savedAt) {
        value = slot.thumbnail?.let { loadImage(it) }
    }
    Card(Modifier.fillMaxWidth().clickable { menu = true }) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(8f / 7f).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(Color.Black)) {
                thumb?.let {
                    Image(it, contentDescription = null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
                }
            }
            Column(Modifier.padding(10.dp)) {
                Text(if (slot.isAuto) "Auto-save" else "Slot ${slot.slot}", style = MaterialTheme.typography.titleSmall)
                Text(
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(slot.savedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Load") }, onClick = { menu = false; onLoad() })
            onOverwrite?.let { DropdownMenuItem(text = { Text("Save over this") }, onClick = { menu = false; it() }) }
            DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
        }
    }
}

internal suspend fun loadImage(file: File): ImageBitmap? = withContext(Dispatchers.IO) {
    BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
}
