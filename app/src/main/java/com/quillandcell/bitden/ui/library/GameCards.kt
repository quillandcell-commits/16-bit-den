package com.quillandcell.bitden.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

/**
 * Generated cover: the app never downloads or bundles box art. A soft gradient whose hue comes
 * from the game's CRC (stable per game) with the title on it. Phase 5 adds the user's own
 * in-game screenshots as covers.
 */
@Composable
fun GameCover(game: GameEntity, modifier: Modifier = Modifier) {
    val hue = ((game.crc32 and 0xFFFFFFFFL) % 360).toFloat()
    val top = Color.hsl(hue, 0.45f, 0.42f)
    val bottom = Color.hsl((hue + 40f) % 360f, 0.55f, 0.22f)
    // The player's own screenshot ("Use this picture as the game's cover"), if any.
    val cover by produceState<ImageBitmap?>(null, game.coverPath) {
        value = game.coverPath?.let { path ->
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
        }
    }
    Box(
        modifier
            .aspectRatio(4f / 3f)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(top, bottom))),
    ) {
        cover?.let { img ->
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
            // Darken the bottom so the title stays readable over any picture.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
        }
        Text(
            game.displayTitle,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
        )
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

/** Grid card: tap to play, ⋮ (or long-press) for details. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameCard(game: GameEntity, onPlay: () -> Unit, onDetails: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth().combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game details", onClick = onPlay, onLongClick = onDetails)) {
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
                IconButton(onClick = onDetails) { Icon(Icons.Filled.MoreVert, contentDescription = "Details for ${game.displayTitle}") }
            }
        }
    }
}

/** Compact card for the "Continue playing" row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentGameCard(game: GameEntity, onPlay: () -> Unit, onDetails: () -> Unit) {
    Column(
        Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game details", onClick = onPlay, onLongClick = onDetails),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        GameCover(game, Modifier.fillMaxWidth())
        Text(formatPlayTime(game.playTimeSeconds), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun formatPlayTime(seconds: Long): String = when {
    seconds < 60 -> "Just started"
    seconds < 3600 -> "${seconds / 60} min played"
    else -> "%.1f h played".format(seconds / 3600.0)
}
