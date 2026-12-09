package com.quillandcell.bitden.family

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

// The Den family on screen: a row of sister apps on the home screen, the "More Dens" list in
// the ⚙ menu, and the "we found games for ..." note. Never shown during play.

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

/** The badge: a coloured cartridge-like square with a short label. */
@Composable
fun DenBadge(app: DenApp, size: Int = 52) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.3f).dp)).background(Color(app.color)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            app.badge,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(4.dp),
        )
    }
}

/** Home screen: "More from the Den family" — one compact card per sister app. */
@Composable
fun DenFamilyRow(apps: List<DenApp>, installed: Set<String>) {
    val context = LocalContext.current
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(apps, key = { it.packageName }) { app ->
            Surface(
                onClick = { openDenApp(context, app) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.width(220.dp),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DenBadge(app, size = 44)
                        Text(app.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Text(
                        app.tagline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.heightIn(min = 32.dp),
                    )
                    Text(
                        if (app.packageName in installed) "Open ›" else "Get it on Google Play ›",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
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
            DenBadge(app)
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { openDenApp(context, app) }) { Text(if (installed) "Open ${app.name}" else "Get ${app.name}") }
                    TextButton(onClick = onDismiss) { Text("Not now") }
                }
            }
        }
    }
}

/** ⚙ → More Dens: the whole family in a list. */
@Composable
fun DenFamilyDialog(apps: List<DenApp>, installed: Set<String>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("More from the Den family") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.heightIn(max = 420.dp)) {
                item {
                    Text(
                        "Emulators made with the same care: no ads, no tracking, bring your own games.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(apps, key = { it.packageName }) { app ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DenBadge(app, size = 44)
                        Column(Modifier.weight(1f)) {
                            Text(app.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(app.tagline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FilledTonalButton(onClick = { openDenApp(context, app) }) {
                            Text(if (app.packageName in installed) "Open" else "Get")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
