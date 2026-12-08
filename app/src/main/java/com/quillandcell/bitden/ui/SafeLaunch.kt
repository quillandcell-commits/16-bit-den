package com.quillandcell.bitden.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.ui.platform.UriHandler

/**
 * Some devices (Android TV boxes, stripped custom ROMs, locked-down work profiles) have no
 * system file picker or no browser. Opening one must show a message, never crash the app.
 */
fun <I> ActivityResultLauncher<I>.launchSafely(input: I, context: Context, what: String = "the file picker") {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "This device has no app to open $what.", Toast.LENGTH_LONG).show()
    } catch (e: SecurityException) {
        Toast.makeText(context, "Android blocked $what on this device.", Toast.LENGTH_LONG).show()
    }
}

/** [UriHandler.openUri] throws IllegalArgumentException when no browser is installed. */
fun UriHandler.openSafely(url: String, context: Context) {
    try {
        openUri(url)
    } catch (e: Exception) {
        Toast.makeText(context, "No browser found. The address is: $url", Toast.LENGTH_LONG).show()
    }
}
