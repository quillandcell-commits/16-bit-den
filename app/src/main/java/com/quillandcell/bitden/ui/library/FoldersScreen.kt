package com.quillandcell.bitden.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.data.db.FolderWithCount
import com.quillandcell.bitden.data.db.RomFolderEntity
import java.text.DateFormat
import java.util.Date

/** Folders the user has granted. Removing one forgets its games (battery saves are kept). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(
    folders: List<FolderWithCount>,
    scanning: Boolean,
    onBack: () -> Unit,
    onAddFolder: () -> Unit,
    onRescan: () -> Unit,
    onRemove: (RomFolderEntity) -> Unit,
) {
    var confirmRemove by remember { mutableStateOf<RomFolderEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Game folders") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = onRescan, enabled = !scanning) { Icon(Icons.Filled.Refresh, contentDescription = "Rescan") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAddFolder, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add folder") })
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "The app only reads these folders, through Android's folder picker. Subfolders are included.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (folders.isEmpty()) {
                item { Text("No folders yet. Tap “Add folder” and pick the folder with your game files.", modifier = Modifier.padding(vertical = 24.dp)) }
            }
            items(folders, key = { it.folder.id }) { item ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.folder.displayName, style = MaterialTheme.typography.titleMedium)
                            val scanned = item.folder.lastScanAt?.let {
                                " · scanned " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
                            } ?: " · not scanned yet"
                            Text(
                                "${item.gameCount} game${if (item.gameCount == 1) "" else "s"}$scanned",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { confirmRemove = item.folder }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove ${item.folder.displayName}")
                        }
                    }
                }
            }
        }
    }

    confirmRemove?.let { folder ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove “${folder.displayName}”?") },
            text = {
                Text(
                    "Its games leave the library (favorites and play time for them are forgotten). " +
                        "Your game files and battery saves are not deleted, and adding the folder again brings the saves back.",
                )
            },
            confirmButton = { TextButton(onClick = { onRemove(folder); confirmRemove = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } },
        )
    }
}
