package com.quillandcell.bitden.settings

/**
 * Where the picture sits in one orientation. [sizePercent] 50-100 of the largest picture that
 * fits; [position] 0 = against the top, 0.5 = centred, 1 = against the bottom.
 */
data class PicturePlacement(val sizePercent: Int = 100, val position: Float = 0.5f) {
    fun encode(): String = "$sizePercent,$position"

    companion object {
        val LANDSCAPE_DEFAULT = PicturePlacement(100, 0.5f)
        val PORTRAIT_DEFAULT = PicturePlacement(100, 0f) // across the top, controls below

        fun decode(encoded: String?, default: PicturePlacement): PicturePlacement {
            val parts = encoded?.split(',') ?: return default
            val size = parts.getOrNull(0)?.toIntOrNull() ?: return default
            val pos = parts.getOrNull(1)?.toFloatOrNull()?.takeIf { !it.isNaN() } ?: return default
            return PicturePlacement(size.coerceIn(50, 100), pos.coerceIn(0f, 1f))
        }
    }
}
