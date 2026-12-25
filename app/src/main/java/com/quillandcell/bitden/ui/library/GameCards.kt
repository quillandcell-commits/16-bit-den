package com.quillandcell.bitden.ui.library

import com.quillandcell.bitden.ui.emulator.ownSettingsNote
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.bitden.DenApplication
import com.quillandcell.bitden.covers.CoverKind
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.rom.SnesHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Short, friendly labels for the library ("USA", "SA-1"...). */
internal fun GameEntity.regionLabel(): String? =
    runCatching { SnesHeader.Region.valueOf(region ?: "") }.getOrNull()?.let {
        when (it) {
            SnesHeader.Region.NORTH_AMERICA -> "USA"
            SnesHeader.Region.JAPAN -> "Japan"
            SnesHeader.Region.OTHER -> null
            else -> it.label
        }
    }

internal fun GameEntity.chipLabel(): String? =
    runCatching { SnesHeader.Chip.valueOf(chip ?: "") }.getOrNull()
        ?.takeIf { it != SnesHeader.Chip.NONE }?.label

/** "16-bit · SFC · USA": system and file format for the list view. */
internal fun GameEntity.formatLabel(): String =
    listOfNotNull("16-bit", fileName.substringAfterLast('.', "").uppercase().ifEmpty { null }, regionLabel()).joinToString(" · ")

internal fun lastPlayedLabel(game: GameEntity): String =
    game.lastPlayedAt?.let {
        "Played " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    } ?: "Not played yet"

// The Den look: deep plum tiles with lavender and cream (matches the launcher icon).
private val TilePlum = Color(0xFF2B1B4A)
private val TileDeepPlum = Color(0xFF1A1030)
private val TileLavender = Color(0xFFB9A7F5)
private val TileCream = Color(0xFFFFF4E0)

/**
 * A game's cover: the player's own picture, a same-named local image, downloaded box art, or
 * (when there is none) a placeholder tile with the title in the app's colors.
 */
@Composable
fun GameCover(game: GameEntity, modifier: Modifier = Modifier, showTitleOnPlaceholder: Boolean = true, compact: Boolean = false) {
    val covers = (LocalContext.current.applicationContext as DenApplication).covers
    val version by covers.version.collectAsState()
    val loaded by produceState<Pair<ImageBitmap, CoverKind>?>(null, game.id, game.coverPath, game.crc32, version) {
        val cover = withContext(Dispatchers.IO) { covers.coverFor(game) }
        value = cover?.let { c -> covers.bitmap(c)?.asImageBitmap()?.let { it to c.kind } }
    }
    Box(
        modifier
            .aspectRatio(4f / 3f)
            .clip(RoundedCornerShape(if (compact) 8.dp else 12.dp))
            .background(Brush.linearGradient(listOf(TilePlum, TileDeepPlum))),
    ) {
        val img = loaded
        if (img != null) {
            val (bitmap, kind) = img
            Image(
                bitmap,
                contentDescription = null,
                // Box art keeps its whole picture; in-game pictures fill the tile (sharp pixels).
                contentScale = if (kind == CoverKind.USER) ContentScale.Crop else ContentScale.Fit,
                filterQuality = if (kind == CoverKind.USER) FilterQuality.None else FilterQuality.Medium,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Placeholder(game, showTitleOnPlaceholder, compact)
        }
        if (!compact) {
            game.chipLabel()?.let { chip ->
                Surface(
                    color = Color.Black.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                ) {
                    Text(chip, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            if (game.isFavorite) {
                Icon(
                    Icons.Filled.Favorite, contentDescription = "Favorite", tint = Color(0xFFF2B8C6),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp),
                )
            }
        }
    }
}

/** No cover: the title on a plum tile with a lavender frame, so the grid never looks broken. */
@Composable
private fun Placeholder(game: GameEntity, showTitle: Boolean, compact: Boolean) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(if (compact) 3.dp else 6.dp)
            .border(1.dp, TileLavender.copy(alpha = 0.35f), RoundedCornerShape(if (compact) 6.dp else 9.dp)),
        contentAlignment = Alignment.Center,
    ) {
        // A thin lavender band, like a cartridge label.
        Box(Modifier.align(Alignment.TopCenter).padding(top = if (compact) 6.dp else 12.dp).fillMaxWidth(0.4f).height(if (compact) 2.dp else 4.dp).background(TileLavender.copy(alpha = 0.6f), RoundedCornerShape(2.dp)))
        if (compact) {
            Text(
                game.displayTitle.take(2).uppercase(),
                color = TileCream, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            )
        } else if (showTitle) {
            Text(
                game.displayTitle,
                color = TileCream,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        }
    }
}

/** Long-press menu entries for one game (grid tiles and list rows). */
class GameMenuActions(
    val onPlay: (GameEntity) -> Unit,
    val onDetails: (GameEntity) -> Unit,
    val onToggleFavorite: (GameEntity) -> Unit,
    /** "Set cover…": pick one of the player's own photos or image files. */
    val onSetCover: (GameEntity) -> Unit,
    /** "Reset cover": back to the automatic cover. */
    val onResetCover: (GameEntity) -> Unit,
    /** "Game settings…": this game's own picture, play and control choices. */
    val onGameSettings: (GameEntity) -> Unit = {},
    /** How many settings of its own each game has. */
    val ownSettings: Map<Long, Int> = emptyMap(),
)

@Composable
private fun GameLongPressMenu(game: GameEntity, expanded: Boolean, onDismiss: () -> Unit, menu: GameMenuActions) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("Play") }, onClick = { onDismiss(); menu.onPlay(game) })
        DropdownMenuItem(text = { Text(if (game.isFavorite) "Remove from favorites" else "Add to favorites") }, onClick = { onDismiss(); menu.onToggleFavorite(game) })
        HorizontalDivider()
        DropdownMenuItem(text = { Text("Set cover…") }, onClick = { onDismiss(); menu.onSetCover(game) })
        if (game.coverPath != null) {
            DropdownMenuItem(text = { Text("Reset cover") }, onClick = { onDismiss(); menu.onResetCover(game) })
        }
        val note = ownSettingsNote(menu.ownSettings[game.id] ?: 0)
        DropdownMenuItem(
            text = {
                Column {
                    Text("Game settings…")
                    if (note != null) {
                        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            onClick = { onDismiss(); menu.onGameSettings(game) },
        )
        HorizontalDivider()
        DropdownMenuItem(text = { Text("Details…") }, onClick = { onDismiss(); menu.onDetails(game) })
    }
}

/** Grid tile: tap to play, long-press for the game menu, ⋮ for details. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameCard(game: GameEntity, menu: GameMenuActions, modifier: Modifier = Modifier) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Card(Modifier.fillMaxWidth().combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game menu", onClick = { menu.onPlay(game) }, onLongClick = { menuOpen = true })) {
            Column {
                GameCover(game, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 10.dp, top = 6.dp, bottom = 8.dp)) {
                        Text(game.displayTitle, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(game.regionLabel(), game.fileName.substringAfterLast('.').uppercase()).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { menu.onDetails(game) }) { Icon(Icons.Filled.MoreVert, contentDescription = "Details for ${game.displayTitle}") }
                }
            }
        }
        GameLongPressMenu(game, menuOpen, { menuOpen = false }, menu)
    }
}

/** List row: small cover, title, system/format, last played. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameRow(game: GameEntity, menu: GameMenuActions, modifier: Modifier = Modifier) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Card(Modifier.fillMaxWidth().combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game menu", onClick = { menu.onPlay(game) }, onLongClick = { menuOpen = true })) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GameCover(game, Modifier.width(72.dp), compact = true)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            game.displayTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (game.isFavorite) {
                            Icon(Icons.Filled.Favorite, contentDescription = "Favorite", tint = Color(0xFFF2B8C6), modifier = Modifier.padding(start = 6.dp).size(14.dp))
                        }
                    }
                    Text(
                        listOfNotNull(game.formatLabel(), game.chipLabel()).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        lastPlayedLabel(game), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
                IconButton(onClick = { menu.onDetails(game) }) { Icon(Icons.Filled.MoreVert, contentDescription = "Details for ${game.displayTitle}") }
            }
        }
        GameLongPressMenu(game, menuOpen, { menuOpen = false }, menu)
    }
}

/** Compact card for the "Continue playing" row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentGameCard(game: GameEntity, onPlay: () -> Unit, onDetails: () -> Unit) {
    Column(
        Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game details", onClick = onPlay, onLongClick = onDetails),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        GameCover(game, Modifier.fillMaxWidth())
        Text(game.displayTitle, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(formatPlayTime(game.playTimeSeconds), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun formatPlayTime(seconds: Long): String = when {
    seconds < 60 -> "Just started"
    seconds < 3600 -> "${seconds / 60} min played"
    else -> "%.1f h played".format(seconds / 3600.0)
}
