package com.quillandcell.bitden.ui.emulator

import androidx.compose.ui.graphics.Color

/**
 * Colour styles for the touch controls (our own designs). [base] fills a control, [line]
 * outlines and labels it, [pressed] fills it while held. Alphas are for the default opacity
 * and scale with the opacity slider.
 */
enum class TouchTheme(val label: String, val base: Color, val line: Color, val pressed: Color) {
    LAVENDER("Lavender", Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.75f), Color(0xFFB9A7F5).copy(alpha = 0.85f)),
    MIDNIGHT("Midnight", Color(0xFF0B1020).copy(alpha = 0.55f), Color(0xFF7FE3FF).copy(alpha = 0.85f), Color(0xFF39C6F0).copy(alpha = 0.85f)),
    SUNSET("Sunset", Color(0xFF3A1A12).copy(alpha = 0.45f), Color(0xFFFFC9A3).copy(alpha = 0.9f), Color(0xFFFF7A59).copy(alpha = 0.85f)),
    OUTLINE("Outline", Color.Transparent, Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.45f));

    companion object {
        fun of(name: String?): TouchTheme = entries.firstOrNull { it.name == name } ?: LAVENDER
    }
}
