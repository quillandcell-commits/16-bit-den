package com.quillandcell.bitden.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// 16-Bit Den brand: lavender + deep plum (matches the launcher icon).
private val Lavender = Color(0xFFB9A7F5)
private val Plum = Color(0xFF2B1B4A)
private val DeepPlum = Color(0xFF1A1030)
private val Cream = Color(0xFFFFF4E0)

private val DarkColors = darkColorScheme(
    primary = Lavender,
    onPrimary = DeepPlum,
    secondary = Color(0xFFF2B8C6),
    background = DeepPlum,
    surface = Color(0xFF221638),
    surfaceVariant = Plum,
    onBackground = Cream,
    onSurface = Cream,
    // Cards, tiles, menus, sheets and dialogs: plum steps instead of Material's default greys.
    surfaceContainerLowest = Color(0xFF150C27),
    surfaceContainerLow = Color(0xFF1F1435),
    surfaceContainer = Color(0xFF261A40),
    surfaceContainerHigh = Color(0xFF2D2049),
    surfaceContainerHighest = Color(0xFF352753),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B47A8),
    secondary = Color(0xFF9A4B66),
    background = Color(0xFFFBF8FF),
    surface = Color(0xFFFBF8FF),
)

@Composable
fun DenTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false, // brand colors by default; Material You can be a setting later
    content: @Composable () -> Unit,
) {
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
