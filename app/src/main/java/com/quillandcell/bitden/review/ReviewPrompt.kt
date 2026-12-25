package com.quillandcell.bitden.review

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * One-time "rate the app" question (same rule and look as DS Den and the rest of the Den family):
 * asked once, after the player has had 3 play sessions of at least 5 minutes, and only on the home
 * or library screen, never during play. It never asks again, whatever the answer.
 *
 * 16-Bit Den is GPL v3, so instead of Google's closed-source in-app review library it uses its own
 * small question and opens the app's Google Play page. Nothing is sent anywhere.
 */
object ReviewPrompt {
    private const val PREFS = "review_prompt"
    private const val KEY_SESSIONS = "long_sessions"
    private const val KEY_ASKED = "asked"
    const val MIN_SESSION_SECS = 5 * 60L
    const val SESSIONS_NEEDED = 3

    /** Counts a finished play session; only ones of 5+ minutes count. */
    fun recordSession(ctx: Context, secs: Long) {
        if (secs < MIN_SESSION_SECS) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putInt(KEY_SESSIONS, p.getInt(KEY_SESSIONS, 0) + 1).apply()
    }

    fun shouldAsk(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return isDue(p.getBoolean(KEY_ASKED, false), p.getInt(KEY_SESSIONS, 0))
    }

    /** Pure rule, unit-tested. */
    fun isDue(asked: Boolean, sessions: Int) = !asked && sessions >= SESSIONS_NEEDED

    /** Marks it asked, so it can never repeat. */
    fun markAsked(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ASKED, true).apply()
    }

    fun openStore(ctx: Context) {
        val id = ctx.packageName
        fun open(uri: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            open("market://details?id=$id")
        } catch (_: ActivityNotFoundException) {
            runCatching { open("https://play.google.com/store/apps/details?id=$id") }
        }
    }
}

/** "Rate 16-Bit Den?" Shown once when it's due. Only used on the home and library screens. */
@Composable
fun ReviewPromptDialog() {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!ReviewPrompt.shouldAsk(ctx)) return@LaunchedEffect
        delay(1500) // let the screen settle first
        ReviewPrompt.markAsked(ctx) // asked once, whatever the answer
        open = true
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Rate 16-Bit Den?") },
        text = { Text("A quick rating on Google Play helps other players find it. We'll only ask once.") },
        confirmButton = {
            Button(onClick = { open = false; ReviewPrompt.openStore(ctx) }) { Text("Rate on Google Play") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Not now") } },
    )
}
