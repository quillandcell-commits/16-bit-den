package com.quillandcell.bitden.ui.licenses

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.ui.openSafely

/** Source code of this app (GPLv3 requires offering it to everyone who gets the app). */
const val APP_SOURCE_URL = "https://github.com/quillandcell-commits/16-bit-den"
const val BSNES_SOURCE_URL = "https://github.com/libretro/bsnes"

private data class LicenseDoc(val title: String, val asset: String)

private val DOCS = listOf(
    LicenseDoc("Third-party notices (bsnes, Oboe, AndroidX, ...)", "licenses/NOTICES.txt"),
    LicenseDoc("GNU General Public License v3 (full text)", "licenses/GPLv3.txt"),
    LicenseDoc("Apache License 2.0 (full text)", "licenses/Apache-2.0.txt"),
)

/**
 * In-app "Open Source Licenses" screen. 16-Bit Den is free software under the GPLv3 because it
 * is built on the bsnes emulator; the full license text and the source links are shown here.
 */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var open by remember { mutableStateOf<LicenseDoc?>(null) }
    BackHandler(enabled = open != null) { open = null }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (open != null) open = null else onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(open?.title ?: "Open source licenses", style = MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider()

            val doc = open
            if (doc != null) {
                val text = remember(doc) {
                    runCatching { context.assets.open(doc.asset).bufferedReader().use { it.readText() } }
                        .getOrDefault("Couldn't load ${doc.asset}")
                }
                SelectionContainer {
                    Text(
                        text,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    )
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text(
                        "16-Bit Den is free software: you can redistribute it and/or modify it under the " +
                            "terms of the GNU General Public License, version 3. It is built on bsnes " +
                            "(© byuu and contributors, GPLv3). It comes with ABSOLUTELY NO WARRANTY.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { uriHandler.openSafely(APP_SOURCE_URL, context) }) { Text("App source code: $APP_SOURCE_URL") }
                    TextButton(onClick = { uriHandler.openSafely(BSNES_SOURCE_URL, context) }) { Text("bsnes source code: $BSNES_SOURCE_URL") }
                    Text(
                        "No games, BIOS or firmware files, or box art are included. You play your own legally obtained game files.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    HorizontalDivider()
                    DOCS.forEach { d ->
                        Text(
                            d.title,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { open = d }.padding(vertical = 16.dp),
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
