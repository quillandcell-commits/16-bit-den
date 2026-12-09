package com.quillandcell.bitden.emu

/**
 * SNES controller buttons. [bit] matches libretro's RETRO_DEVICE_ID_JOYPAD_* numbering and the
 * native PadBit enum, so a mask can go straight to NativeBridge.nativeSetButtons().
 */
enum class SnesButton(val bit: Int) {
    B(1 shl 0), Y(1 shl 1), SELECT(1 shl 2), START(1 shl 3),
    UP(1 shl 4), DOWN(1 shl 5), LEFT(1 shl 6), RIGHT(1 shl 7),
    A(1 shl 8), X(1 shl 9), L(1 shl 10), R(1 shl 11);
}

/** Aspect ratio choices understood by the native renderer. */
enum class AspectMode(val nativeValue: Int, val label: String) {
    PIXEL_PERFECT_8_7(0, "8:7 pixel-perfect"),
    CRT_4_3(1, "4:3 TV"),
    /** Fills the whole screen in landscape (pixels get stretched); full width at 4:3 in portrait. */
    STRETCH(2, "Stretch to fill"),
}

/** Picture filters understood by the native renderer (gl_renderer.cpp, same order). */
enum class ShaderMode(val nativeValue: Int, val label: String, val description: String) {
    PIXEL(0, "Pixel-perfect", "Sharp square pixels, exactly as the console drew them"),
    SHARP_BILINEAR(1, "Sharp bilinear", "Crisp pixels with smooth edges at any screen size"),
    CRT_SCANLINES(2, "CRT scanlines", "Subtle dark lines between rows, like a TV"),
    LCD_GRID(3, "LCD grid", "Each pixel as a little cell, like a handheld screen"),
}
