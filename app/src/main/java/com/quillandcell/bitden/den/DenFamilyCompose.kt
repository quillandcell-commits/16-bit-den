package com.quillandcell.bitden.den

import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect

// Compose wrappers for the shared, View-based DenFamily.kt (that file stays identical in every
// Den app; this one is 16-Bit Den's own glue).

/** DenFamily.Style from this app's theme: surface, text, dim text, accent, text-on-accent. */
@Composable
fun rememberDenStyle(): DenFamily.Style {
    val c = MaterialTheme.colorScheme
    return remember(c) {
        DenFamily.Style(
            surface = c.surfaceContainerHigh.toArgb(),
            text = c.onSurface.toArgb(),
            textDim = c.onSurfaceVariant.toArgb(),
            accent = c.primary.toArgb(),
            onAccent = c.onPrimary.toArgb(),
        )
    }
}

/** Counts resumes, so the shared views are rebuilt and "Open" / "Get it" stay current. */
@Composable
private fun rememberResumeCount(): Int {
    var count by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        count++
        onPauseOrDispose { }
    }
    return count
}

/** Home screen: "More from the Den" (nothing at all when no sister app is visible). */
@Composable
fun DenHomeSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (remember { DenFamily.visible(context).isEmpty() }) return
    val style = rememberDenStyle()
    key(rememberResumeCount(), style) {
        AndroidView(
            factory = { ctx -> DenFamily.homeSection(ctx, style) ?: View(ctx) },
            modifier = modifier.fillMaxWidth().padding(top = 18.dp),
        )
    }
}

/** ⚙ → More from the Den: the settings rows in a dialog (16-Bit Den has no settings page). */
@Composable
fun DenMoreDialog(onDismiss: () -> Unit) {
    val style = rememberDenStyle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("More from the Den") },
        text = {
            key(rememberResumeCount(), style) {
                AndroidView(
                    factory = { ctx ->
                        LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            DenFamily.settingsRows(ctx, style).forEach(::addView)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** A sister app's real launcher icon (null-safe: empty if the drawables are missing). */
@Composable
fun DenAppIcon(packageName: String, sizeDp: Int, modifier: Modifier = Modifier) {
    val app = remember(packageName) { DenFamily.APPS.firstOrNull { it.packageName == packageName } } ?: return
    AndroidView(
        factory = { ctx ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                DenFamily.icon(ctx, app)?.let(::setImageDrawable)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        },
        modifier = modifier.size(sizeDp.dp).clip(RoundedCornerShape((sizeDp * 0.22f).dp)),
    )
}
