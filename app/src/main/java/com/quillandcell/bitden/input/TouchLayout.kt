package com.quillandcell.bitden.input

/**
 * On-screen controls and where they sit. Pure Kotlin (no Android), unit-tested on the JVM.
 *
 * Positions are fractions of the screen (0..1), so a layout survives different screen sizes.
 * Sizes are in dp at scale 1.0; the user's scale slider multiplies them.
 */
enum class ControlId(val baseWidthDp: Float, val baseHeightDp: Float) {
    DPAD(150f, 150f),
    FACE(164f, 164f),       // the A/B/X/Y diamond
    L(76f, 40f),
    R(76f, 40f),
    SELECT(64f, 28f),
    START(64f, 28f),
    REWIND(48f, 48f),       // hold to rewind
    FAST_FORWARD(48f, 48f), // tap to toggle fast-forward
    MENU(44f, 44f),         // opens the Quick Menu
}

data class Placement(val x: Float, val y: Float)

data class TouchLayout(
    val placements: Map<ControlId, Placement>,
    val scale: Float = 1f,
    val opacity: Float = 0.55f,
) {
    fun placement(id: ControlId): Placement = placements[id] ?: defaultFor(id)

    private fun defaultFor(id: ControlId): Placement = PORTRAIT_DEFAULT.placements.getValue(id)

    fun moved(id: ControlId, to: Placement) =
        copy(placements = placements + (id to Placement(to.x.coerceIn(0f, 1f), to.y.coerceIn(0f, 1f))))

    /** Compact text form for SharedPreferences / the game_settings table. */
    fun encode(): String = buildString {
        append("v1|").append(scale).append('|').append(opacity).append('|')
        ControlId.entries.joinTo(this, ";") { id ->
            val p = placement(id)
            "${id.name}:${p.x},${p.y}"
        }
    }

    companion object {
        const val MIN_SCALE = 0.6f
        const val MAX_SCALE = 1.6f
        const val MIN_OPACITY = 0.15f
        const val MAX_OPACITY = 1f

        /** Portrait: picture on top, controls in the lower half. */
        val PORTRAIT_DEFAULT = TouchLayout(
            mapOf(
                ControlId.DPAD to Placement(0.24f, 0.76f),
                ControlId.FACE to Placement(0.76f, 0.76f),
                ControlId.L to Placement(0.13f, 0.57f),
                ControlId.R to Placement(0.87f, 0.57f),
                ControlId.SELECT to Placement(0.40f, 0.94f),
                ControlId.START to Placement(0.60f, 0.94f),
                ControlId.REWIND to Placement(0.36f, 0.57f),
                ControlId.FAST_FORWARD to Placement(0.64f, 0.57f),
                ControlId.MENU to Placement(0.50f, 0.57f),
            ),
        )

        /** Landscape: picture in the middle, controls on both sides. */
        val LANDSCAPE_DEFAULT = TouchLayout(
            mapOf(
                ControlId.DPAD to Placement(0.11f, 0.64f),
                ControlId.FACE to Placement(0.89f, 0.64f),
                ControlId.L to Placement(0.08f, 0.13f),
                ControlId.R to Placement(0.92f, 0.13f),
                ControlId.SELECT to Placement(0.43f, 0.93f),
                ControlId.START to Placement(0.57f, 0.93f),
                ControlId.REWIND to Placement(0.06f, 0.33f),
                ControlId.FAST_FORWARD to Placement(0.94f, 0.33f),
                ControlId.MENU to Placement(0.97f, 0.05f),
            ),
        )

        fun default(landscape: Boolean) = if (landscape) LANDSCAPE_DEFAULT else PORTRAIT_DEFAULT

        /** Unknown or damaged text falls back to [fallback] (never crashes on old data). */
        fun decode(text: String?, fallback: TouchLayout): TouchLayout {
            if (text.isNullOrBlank()) return fallback
            return runCatching {
                val parts = text.split('|')
                require(parts.size == 4 && parts[0] == "v1")
                val scale = parts[1].toFloat().coerceIn(MIN_SCALE, MAX_SCALE)
                val opacity = parts[2].toFloat().coerceIn(MIN_OPACITY, MAX_OPACITY)
                val placements = fallback.placements.toMutableMap()
                for (entry in parts[3].split(';')) {
                    val (name, coords) = entry.split(':')
                    val id = ControlId.entries.firstOrNull { it.name == name } ?: continue
                    val (x, y) = coords.split(',').map { it.toFloat().coerceIn(0f, 1f) }
                    placements[id] = Placement(x, y)
                }
                TouchLayout(placements, scale, opacity)
            }.getOrDefault(fallback)
        }
    }
}

/** A portrait and a landscape layout, stored together (one per game, or the global one). */
data class LayoutPair(val portrait: TouchLayout, val landscape: TouchLayout) {
    fun forOrientation(landscape: Boolean) = if (landscape) this.landscape else portrait
    fun with(landscape: Boolean, layout: TouchLayout) =
        if (landscape) copy(landscape = layout) else copy(portrait = layout)

    fun encode(): String = portrait.encode() + "#" + landscape.encode()

    companion object {
        val DEFAULT = LayoutPair(TouchLayout.PORTRAIT_DEFAULT, TouchLayout.LANDSCAPE_DEFAULT)

        fun decode(text: String?): LayoutPair {
            if (text.isNullOrBlank()) return DEFAULT
            val halves = text.split('#')
            return LayoutPair(
                TouchLayout.decode(halves.getOrNull(0), TouchLayout.PORTRAIT_DEFAULT),
                TouchLayout.decode(halves.getOrNull(1), TouchLayout.LANDSCAPE_DEFAULT),
            )
        }
    }
}
