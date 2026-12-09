package com.quillandcell.bitden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One page of the first-run tour. */
internal data class WelcomePage(val title: String, val body: String)

/**
 * The three things people get stuck on (from competitor reviews): where the games come from,
 * how to reach the menu, and whether their saves are safe. Plain words, no jargon.
 */
internal val WELCOME_PAGES = listOf(
    WelcomePage(
        "Bring your own games",
        "16-Bit Den doesn't come with games. Tap \"Choose my games folder\" (or Add games) and pick the folder where you keep " +
            "your own game files (.sfc, .smc, .zip or .7z). Pick the folder itself, not a file inside it.\n\n" +
            "Added more games later? Tap ⚙ on the home screen, then Rescan folders.",
    ),
    WelcomePage(
        "Playing",
        "Tap ☰ in the corner of the game (or press Back) for the Quick Menu: save states, cheats, picture size " +
            "and position, volume, and controls.\n\n" +
            "Connect a controller and the touch buttons hide by themselves. Edit touch layout lets you move and " +
            "resize every button.",
    ),
    WelcomePage(
        "Your saves are safe",
        "When a game saves, 16-Bit Den writes it to your phone within seconds, and Auto-save keeps your exact spot " +
            "whenever you leave or swipe the app away.\n\n" +
            "In My library, press and hold a game for its details: export its save (.srm) to use on a PC or another phone. " +
            "Save sync on the home screen can also keep every save copied to a folder you choose.",
    ),
)

@Composable
fun WelcomeCards(onDone: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val last = page == WELCOME_PAGES.lastIndex
    val current = WELCOME_PAGES[page.coerceIn(0, WELCOME_PAGES.lastIndex)]
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(current.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(current.body, style = MaterialTheme.typography.bodyMedium)
                PageDots(page, WELCOME_PAGES.size)
            }
        },
        confirmButton = {
            TextButton(onClick = { if (last) onDone() else page++ }) { Text(if (last) "Let's play" else "Next") }
        },
        dismissButton = {
            if (page > 0) {
                TextButton(onClick = { page-- }) { Text("Back") }
            } else {
                TextButton(onClick = onDone) { Text("Skip") }
            }
        },
    )
}

@Composable
private fun PageDots(page: Int, count: Int) {
    Row(
        Modifier.semantics { contentDescription = "Page ${page + 1} of $count" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(count) { i ->
            val color = if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(8.dp).background(color, CircleShape))
        }
    }
}
