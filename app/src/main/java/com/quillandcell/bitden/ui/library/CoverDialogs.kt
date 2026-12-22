package com.quillandcell.bitden.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.quillandcell.bitden.covers.CoverProgress

/**
 * Asked once, at first launch: "Download cover art for your games?". Yes is the default:
 * the highlighted button, and also what Back does.
 */
@Composable
fun CoverArtPrompt(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(true) },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("Cover art") },
        text = { Text("Download cover art for your games? Only game names are sent, to fetch images. No accounts or tracking.") },
        confirmButton = { Button(onClick = { onAnswer(true) }) { Text("Yes, download") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("No thanks") } },
    )
}

/** Library ⋮ → Cover art: the "Download cover art" switch, Refresh covers and Clear cover cache. */
@Composable
fun CoverArtSettingsDialog(
    downloadOn: Boolean,
    progress: CoverProgress,
    cacheBytes: suspend () -> Long,
    onDownloadChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bytes by produceState(-1L, progress.found, progress.running) { value = cacheBytes() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cover art") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Download cover art", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Box art from the libretro-thumbnails collection on GitHub. Only the game's name is sent, " +
                                "in the picture's address. Downloads run on Wi-Fi; Refresh covers works on any connection.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = downloadOn, onCheckedChange = onDownloadChange)
                }
                Text(
                    "Your own pictures always come first: long-press a game for Set cover…, or put an image with the " +
                        "same name next to the game file (or in a \"covers\" folder).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (progress.running) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { if (progress.total == 0) 0f else progress.done.toFloat() / progress.total },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("Looking for covers… ${progress.done} / ${progress.total}", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (bytes >= 0) {
                    Text("Cover cache: ${formatBytes(bytes)}", style = MaterialTheme.typography.labelMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefresh, enabled = downloadOn) { Text("Refresh covers") }
                    OutlinedButton(onClick = onClearCache) { Text("Clear cover cache") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

private fun formatBytes(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "${b / 1024} KB"
    else -> "%.1f MB".format(b / (1024.0 * 1024.0))
}
