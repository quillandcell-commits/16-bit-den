package com.quillandcell.bitden.ui.pro

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.billing.StoreState
import com.quillandcell.bitden.settings.ProFeature

/** "16-Bit Den Pro": what's included, one-time price, buy and restore. No subscription, no ads. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProUpgradeSheet(
    isPro: Boolean,
    store: StoreState,
    onBuy: (Activity) -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val activity = LocalContext.current.findActivity()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (isPro) "You have 16-Bit Den Pro ✓" else "16-Bit Den Pro", style = MaterialTheme.typography.headlineSmall)
            Text(
                "One payment, yours forever on every device signed in to this Google account. No subscription, no ads, ever.",
                style = MaterialTheme.typography.bodyMedium,
            )
            ProFeature.entries.forEach { f ->
                Row(verticalAlignment = Alignment.Top) {
                    Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 12.dp))
                    Column {
                        Text(f.label, style = MaterialTheme.typography.bodyLarge)
                        Text(f.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(
                "Free forever: every game, full speed, Pixel-perfect and Sharp bilinear pictures, touch & controller support, 1 save slot plus auto-save.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!isPro) {
                Button(
                    onClick = { activity?.let(onBuy) },
                    enabled = store.ready && !store.pending,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            store.pending -> "Payment pending…"
                            store.price != null -> "Unlock Pro · ${store.price}"
                            else -> "Connecting to Google Play…"
                        },
                    )
                }
            }
            TextButton(onClick = onRestore, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Restore purchases") }
            store.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
