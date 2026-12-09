package com.quillandcell.bitden.family

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.quillandcell.bitden.den.DenAppIcon

// 16-Bit Den's own Den family extras: the "we found games for ..." note and the installed check.
// The shared "More from the Den" section itself lives in den/DenFamily.kt. Never shown during play.

/** Which sister apps are installed, re-checked every time the screen comes back. */
@Composable
fun rememberInstalledDens(apps: List<DenApp>): Set<String> {
    val context = LocalContext.current
    var installed by remember { mutableStateOf(emptySet<String>()) }
    LifecycleResumeEffect(apps) {
        installed = apps.filter { isInstalled(context, it) }.mapTo(HashSet()) { it.packageName }
        onPauseOrDispose { }
    }
    return installed
}

// Needs the <queries> entries for the sister packages in AndroidManifest.xml (Android 11+).
private fun isInstalled(context: Context, app: DenApp): Boolean =
    context.packageManager.getLaunchIntentForPackage(app.packageName) != null

/** Opens the sister app if it's installed, otherwise its Play Store page. */
fun openDenApp(context: Context, target: DenApp) {
    context.packageManager.getLaunchIntentForPackage(target.packageName)?.let { launch ->
        runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onSuccess { return }
    }
    val market = Intent(Intent.ACTION_VIEW, Uri.parse(DenFamily.marketUri(target, ThisDen.PACKAGE)))
    try {
        context.startActivity(market.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        try { // no Play Store app (some handhelds): the web page instead
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DenFamily.webUri(target, ThisDen.PACKAGE))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e2: ActivityNotFoundException) {
            Toast.makeText(context, "Search Google Play for \"${target.name}\"", Toast.LENGTH_LONG).show()
        }
    }
}

/** "We found 14 games for Cartridge Den in your folders" — shown once per sister app until closed. */
@Composable
fun DenFamilyFindCard(app: DenApp, count: Int, installed: Boolean, thisAppName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DenAppIcon(app.packageName, sizeDp = 52)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Found ${if (count == 1) "1 game" else "$count games"} for ${app.name}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val plays = app.tagline.replaceFirstChar { it.lowercase() } // "plays your .gba ..."
                Text(
                    "Your folders have games $thisAppName doesn't play. ${app.name} $plays" +
                        if (installed) ", and it's already on this phone." else ", from the makers of $thisAppName.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Stacked so long app names never squeeze the buttons on narrow phones.
                Column {
                    Button(onClick = { openDenApp(context, app) }) {
                        Text(if (installed) "Open ${app.name}" else "Get ${app.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = onDismiss) { Text("Not now") }
                }
            }
        }
    }
}
