package com.quillandcell.bitden.ui.home

import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.R
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.family.DenApp
import com.quillandcell.bitden.den.DenHomeSection
import com.quillandcell.bitden.den.DenMoreDialog
import com.quillandcell.bitden.family.DenFamilyFindCard
import com.quillandcell.bitden.family.rememberInstalledDens
import com.quillandcell.bitden.ui.launchSafely
import com.quillandcell.bitden.ui.library.LibraryUiState
import com.quillandcell.bitden.ui.library.RecentGameCard
import com.quillandcell.bitden.ui.library.SyncDialog
import com.quillandcell.bitden.ui.library.chipLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime

/** What the home screen can ask the app to do. */
class HomeActions(
    val onOpenLibrary: () -> Unit,
    val onAddGames: () -> Unit,
    val onOpenSingleFile: () -> Unit,
    val onManageFolders: () -> Unit,
    val onRescan: () -> Unit,
    /** Plays from the auto-save if there is one (the "Resume" button). */
    val onResume: (GameEntity) -> Unit,
    /** Plays following the Auto-resume setting (cards in the Recently played row). */
    val onPlay: (GameEntity) -> Unit,
    val hasAutoSave: suspend (GameEntity) -> Boolean,
    /** The picture of where the player left off (the auto-save thumbnail), if any. */
    val resumePicture: suspend (GameEntity) -> File?,
    val patchName: (GameEntity) -> String?,
    val onSetPatch: (GameEntity, Uri) -> Unit,
    val syncFolderName: String?,
    val onPickSyncFolder: (Uri) -> Unit,
    val onSyncNow: () -> Unit,
    val onStopSync: () -> Unit,
    val canExportSaves: Boolean,
    val onBackupAllSaves: (Uri) -> Unit,
    val onHowItWorks: () -> Unit,
    val onLicenses: () -> Unit,
    /** The other Den apps to show (listed ones; debug builds show all). */
    val familyApps: List<DenApp>,
    /** Sister apps with games found in the player's folders. */
    val familyFinds: List<Pair<DenApp, Int>>,
    val onDismissFamilyFind: (DenApp) -> Unit,
    /** ⋮ → Cover art (download switch, Refresh covers, Clear cover cache). */
    val onCoverSettings: () -> Unit = {},
)

/**
 * The front door: what you were playing (one tap to carry on), the four things people come
 * here to do, and the games played lately. The full grid lives one tap away in My library.
 */
@Composable
fun HomeScreen(state: LibraryUiState, actions: HomeActions, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    var settingsOpen by remember { mutableStateOf(false) }
    var syncDialog by remember { mutableStateOf(false) }
    var patchPicker by rememberSaveable { mutableStateOf(false) }
    var familyDialog by rememberSaveable { mutableStateOf(false) }
    val installedDens = rememberInstalledDens(actions.familyApps)
    if (familyDialog) DenMoreDialog(onDismiss = { familyDialog = false })

    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(actions.onBackupAllSaves)
    }
    val syncPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(actions.onPickSyncFolder)
    }
    if (syncDialog) {
        SyncDialog(
            folder = actions.syncFolderName,
            onPick = { syncDialog = false; syncPicker.launchSafely(null, context, "the folder picker") },
            onSyncNow = { syncDialog = false; actions.onSyncNow() },
            onStop = { syncDialog = false; actions.onStopSync() },
            onDismiss = { syncDialog = false },
        )
    }
    if (patchPicker) {
        PatchGamePicker(state.allGames, actions, onDone = { patchPicker = false })
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "header") {
                    Header(
                        settingsOpen = settingsOpen,
                        onSettings = { settingsOpen = true },
                        menu = {
                            DropdownMenu(expanded = settingsOpen, onDismissRequest = { settingsOpen = false }) {
                                DropdownMenuItem(text = { Text("Game folders") }, onClick = { settingsOpen = false; actions.onManageFolders() })
                                DropdownMenuItem(text = { Text("Rescan folders") }, onClick = { settingsOpen = false; actions.onRescan() })
                                DropdownMenuItem(text = { Text("Open a single game file") }, onClick = { settingsOpen = false; actions.onOpenSingleFile() })
                                DropdownMenuItem(text = { Text("Cover art…") }, onClick = { settingsOpen = false; actions.onCoverSettings() })
                                if (actions.canExportSaves) {
                                    DropdownMenuItem(
                                        text = { Text("Back up all battery saves") },
                                        onClick = {
                                            settingsOpen = false
                                            backupPicker.launchSafely("16-Bit Den saves ${java.time.LocalDate.now()}.zip", context)
                                        },
                                    )
                                }
                                HorizontalDivider()
                                if (actions.familyApps.isNotEmpty()) {
                                    DropdownMenuItem(text = { Text("More from the Den") }, onClick = { settingsOpen = false; familyDialog = true })
                                }
                                DropdownMenuItem(text = { Text("How it works") }, onClick = { settingsOpen = false; actions.onHowItWorks() })
                                DropdownMenuItem(text = { Text("Open source licenses") }, onClick = { settingsOpen = false; actions.onLicenses() })
                            }
                        },
                    )
                }

                if (state.scan.running) {
                    item(key = "scan") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(
                                "Looking for games in ${state.scan.folderName ?: "your folders"}…",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                val last = state.recent.firstOrNull()
                item(key = "hero") {
                    when {
                        state.loading -> Spacer(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        last != null -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SectionTitle("Continue playing")
                            ContinueCard(last, actions)
                        }
                        state.totalGames > 0 -> StartCard(
                            title = "Pick a game to start",
                            body = "Your ${gamesLabel(state.totalGames)} are ready in My library. The one you play last shows up here with a big Resume button.",
                            button = "Open my library",
                            onClick = actions.onOpenLibrary,
                        )
                        else -> StartCard(
                            title = "Welcome to your Den",
                            body = "Point the app at the folder where you keep your own 16-bit game files (.sfc, .smc, .zip or .7z). " +
                                "No games are included, and your games never leave your phone.",
                            button = "Choose my games folder",
                            onClick = actions.onAddGames,
                            secondary = "Open a single game file" to actions.onOpenSingleFile,
                        )
                    }
                }

                // "Found 14 games for Cartridge Den": the most likely way people discover a sister app.
                actions.familyFinds.firstOrNull()?.let { (app, count) ->
                    item(key = "family-find") {
                        DenFamilyFindCard(
                            app = app,
                            count = count,
                            installed = app.packageName in installedDens,
                            thisAppName = "16-Bit Den",
                            onDismiss = { actions.onDismissFamilyFind(app) },
                        )
                    }
                }

                item(key = "tiles") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Tile("🎮", Color(0xFF4A3F7A), "My library", gamesLabel(state.totalGames), Modifier.weight(1f), actions.onOpenLibrary)
                            Tile("📂", Color(0xFF2E4A6B), "Add games", "Pick a folder", Modifier.weight(1f), actions.onAddGames)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Tile(
                                "🧩", Color(0xFF5A3A55), "ROM hacks",
                                if (state.totalGames > 0) "Apply a patch" else "Add games first",
                                Modifier.weight(1f),
                            ) { if (state.totalGames > 0) patchPicker = true else actions.onAddGames() }
                            Tile(
                                "🔄", Color(0xFF2F5A4E), "Save sync",
                                actions.syncFolderName?.let { "On: $it" } ?: "Keep saves in a folder",
                                Modifier.weight(1f),
                            ) { syncDialog = true }
                        }
                    }
                }

                val more = state.recent.drop(1)
                if (more.isNotEmpty()) {
                    item(key = "recent") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SectionTitle("Recently played", Modifier.weight(1f))
                                TextButton(onClick = actions.onOpenLibrary) { Text("See all") }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(more, key = { it.id }) { game ->
                                    RecentGameCard(game, onPlay = { actions.onPlay(game) }, onDetails = actions.onOpenLibrary)
                                }
                            }
                        }
                    }
                }

                // The shared "More from the Den" section (den/DenFamily.kt), last on the page.
                item(key = "family") { DenHomeSection() }
            }
        }
    }
}

@Composable
private fun Header(settingsOpen: Boolean, onSettings: () -> Unit, menu: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF2B1B4A)),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(64.dp))
        }
        Column(Modifier.weight(1f)) {
            Text("16-Bit Den", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(greeting(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = onSettings) {
                Icon(Icons.Filled.Settings, contentDescription = if (settingsOpen) "Settings, open" else "Settings")
            }
            menu()
        }
    }
}

private fun greeting(now: LocalTime = LocalTime.now()): String = when (now.hour) {
    in 5..11 -> "Good morning! Ready to play?"
    in 12..16 -> "Good afternoon! Ready to play?"
    in 17..21 -> "Good evening! Ready to play?"
    else -> "Late-night session? Ready to play."
}

private fun gamesLabel(count: Int) = if (count == 1) "1 game" else "$count games"

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = modifier)
}

/** The game played last: its latest picture, how long ago, and one big button. */
@Composable
private fun ContinueCard(game: GameEntity, actions: HomeActions) {
    val canResume by produceState(false, game.id) { value = actions.hasAutoSave(game) }
    val covers = (LocalContext.current.applicationContext as com.quillandcell.bitden.DenApplication).covers
    val coverVersion by covers.version.collectAsState()
    val picture by produceState<ImageBitmap?>(null, game.id, game.lastPlayedAt, game.coverPath, coverVersion) {
        value = withContext(Dispatchers.IO) {
            // Where the player left off; else the game's cover (own picture, local image or box art).
            val file = actions.resumePicture(game) ?: covers.coverFor(game)?.file
            file?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
        }
    }
    val play = { if (canResume) actions.onResume(game) else actions.onPlay(game) }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .background(coverGradient(game))
                .clickable(onClickLabel = if (canResume) "Resume" else "Play", role = Role.Button, onClick = play),
        ) {
            val img = picture
            if (img != null) {
                Image(img, contentDescription = null, contentScale = ContentScale.Crop, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    game.displayTitle,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    game.displayTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle(game),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = play,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE8B04B), contentColor = Color(0xFF1B1530)),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (canResume) "Resume" else "Play", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun subtitle(game: GameEntity): String {
    val parts = mutableListOf<String>()
    game.chipLabel()?.let(parts::add)
    game.lastPlayedAt?.let {
        parts += DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    }
    parts += when {
        game.playTimeSeconds < 60 -> "just started"
        game.playTimeSeconds < 3600 -> "${game.playTimeSeconds / 60}m played"
        else -> "%.1fh played".format(game.playTimeSeconds / 3600.0)
    }
    return parts.joinToString(" · ")
}

private fun coverGradient(game: GameEntity): Brush {
    val hue = ((game.crc32 and 0xFFFFFFFFL) % 360).toFloat()
    return Brush.linearGradient(listOf(Color.hsl(hue, 0.45f, 0.42f), Color.hsl((hue + 40f) % 360f, 0.55f, 0.22f)))
}

/** Shown in place of the Continue card when nothing has been played yet. */
@Composable
private fun StartCard(title: String, body: String, button: String, onClick: () -> Unit, secondary: Pair<String, () -> Unit>? = null) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Stacked, full width: side by side, the second button got squeezed to one letter per line
            // on phones (long labels, large font sizes).
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(button, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                secondary?.let { (label, action) ->
                    OutlinedButton(onClick = action, modifier = Modifier.fillMaxWidth()) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

@Composable
private fun Tile(emoji: String, tint: Color, title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 96.dp),
    ) {
        // Compact enough that "ROM hacks" / "Add games" fit on one line on a 411 dp-wide phone
        // (they were cut to "ROM hac…" with a 52 dp icon and 16 dp padding).
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tint), contentAlignment = Alignment.Center) {
                Text(emoji, style = MaterialTheme.typography.titleLarge)
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** ROM hacks: choose the game, then its patch file (IPS, BPS or UPS). */
@Composable
private fun PatchGamePicker(games: List<GameEntity>, actions: HomeActions, onDone: () -> Unit) {
    val context = LocalContext.current
    var search by rememberSaveable { mutableStateOf("") }
    var chosenId by rememberSaveable { mutableStateOf<Long?>(null) }
    val patchFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = games.firstOrNull { it.id == chosenId }
        if (uri != null && game != null) actions.onSetPatch(game, uri)
        onDone()
    }
    val shown = remember(games, search) {
        val needle = search.trim()
        games.filter { needle.isEmpty() || it.displayTitle.contains(needle, ignoreCase = true) || it.fileName.contains(needle, ignoreCase = true) }
            .sortedBy { it.displayTitle.lowercase() }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Which game is the patch for?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Then pick the patch file (.ips, .bps or .ups). Your game file is never changed, and the patched game keeps its own saves.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(shown, key = { it.id }) { game ->
                        val current = actions.patchName(game)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClickLabel = "Choose a patch for this game") {
                                    chosenId = game.id
                                    patchFile.launchSafely(arrayOf("*/*"), context)
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text(game.displayTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            current?.let {
                                Text("Now playing with $it (choosing again replaces it)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    if (shown.isEmpty()) {
                        item { Text("No games match.", modifier = Modifier.padding(8.dp)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
