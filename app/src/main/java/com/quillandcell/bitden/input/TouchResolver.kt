package com.quillandcell.bitden.input

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** SNES pad bits (same numbering as libretro / SnesButton / the native PadBit enum). */
object PadBits {
    const val B = 1 shl 0
    const val Y = 1 shl 1
    const val SELECT = 1 shl 2
    const val START = 1 shl 3
    const val UP = 1 shl 4
    const val DOWN = 1 shl 5
    const val LEFT = 1 shl 6
    const val RIGHT = 1 shl 7
    const val A = 1 shl 8
    const val X = 1 shl 9
    const val L = 1 shl 10
    const val R = 1 shl 11
}

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun inflate(fraction: Float): Box {
        val dx = width * fraction / 2f
        val dy = height * fraction / 2f
        return Box(left - dx, top - dy, right + dx, bottom + dy)
    }
}

/** Where every control is on a screen of a given size, in pixels. */
class TouchGeometry(
    val screenWidth: Float,
    val screenHeight: Float,
    val density: Float,
    val layout: TouchLayout,
    val visible: Set<ControlId> = ControlId.entries.toSet(),
) {
    private val boxes: Map<ControlId, Box> = visible.associateWith { id ->
        val w = id.baseWidthDp * layout.scale * density
        val h = id.baseHeightDp * layout.scale * density
        val p = layout.placement(id)
        // Keep the whole control on screen.
        val cx = (p.x * screenWidth).coerceIn(w / 2f, (screenWidth - w / 2f).coerceAtLeast(w / 2f))
        val cy = (p.y * screenHeight).coerceIn(h / 2f, (screenHeight - h / 2f).coerceAtLeast(h / 2f))
        Box(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    fun box(id: ControlId): Box? = boxes[id]

    /**
     * The control a new touch at (x, y) belongs to. Touch areas are a bit bigger than what's
     * drawn (thumbs are imprecise); if two overlap, the nearest centre wins.
     */
    fun hit(x: Float, y: Float): ControlId? =
        boxes.entries
            .filter { (id, box) -> box.inflate(if (id == ControlId.DPAD || id == ControlId.FACE) 0.25f else 0.35f).contains(x, y) }
            .minByOrNull { (_, box) -> hypot(x - box.centerX, y - box.centerY) }
            ?.key
}

/** The maths for the two big controls. (dx, dy) = touch position relative to the centre. */
object PadMath {
    /** Fraction of the D-pad radius around the centre that presses nothing. */
    const val DPAD_DEAD_ZONE = 0.22f

    /**
     * 8-way D-pad. Without diagonal assist the 8 directions get 45° each. With it, diagonals
     * get 60° and straight directions 30°, so diagonals are easier to hit and hold.
     */
    fun dpad(dx: Float, dy: Float, radius: Float, diagonalAssist: Boolean): Int {
        if (hypot(dx, dy) < radius * DPAD_DEAD_ZONE) return 0
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() // 0 = right, 90 = down
        if (angle < 0) angle += 360f
        val cardinalHalf = if (diagonalAssist) 15f else 22.5f
        val diagonalHalf = if (diagonalAssist) 30f else 22.5f
        for ((center, mask) in DIRECTIONS) {
            val half = if (center % 90f == 0f) cardinalHalf else diagonalHalf
            var delta = abs(angle - center)
            if (delta > 180f) delta = 360f - delta
            if (delta <= half) return mask
        }
        return 0
    }

    private val DIRECTIONS = listOf(
        0f to PadBits.RIGHT,
        45f to (PadBits.RIGHT or PadBits.DOWN),
        90f to PadBits.DOWN,
        135f to (PadBits.LEFT or PadBits.DOWN),
        180f to PadBits.LEFT,
        225f to (PadBits.LEFT or PadBits.UP),
        270f to PadBits.UP,
        315f to (PadBits.RIGHT or PadBits.UP),
    )

    /** Distance of each face button's centre from the diamond's centre, as a fraction of its size. */
    const val FACE_BUTTON_OFFSET = 0.30f
    /** A button is pressed within this many offsets of its centre (> 0.707 so neighbours overlap). */
    const val FACE_PRESS_RADIUS = 0.78f

    /**
     * Face-button diamond (X top, A right, B bottom, Y left). One thumb presses whatever it's
     * on, and the zone between two neighbours presses BOTH, so you can roll from B to Y+B
     * (Super Mario World run + jump) or slide B -> A without lifting.
     */
    fun face(dx: Float, dy: Float, size: Float): Int {
        val d = size * FACE_BUTTON_OFFSET
        val r = d * FACE_PRESS_RADIUS
        var mask = 0
        if (hypot(dx, dy + d) < r) mask = mask or PadBits.X
        if (hypot(dx - d, dy) < r) mask = mask or PadBits.A
        if (hypot(dx, dy - d) < r) mask = mask or PadBits.B
        if (hypot(dx + d, dy) < r) mask = mask or PadBits.Y
        return mask
    }

    /** Button centres (relative to the diamond centre) for drawing. */
    fun faceButtonCenters(size: Float): List<Pair<Int, Pair<Float, Float>>> {
        val d = size * FACE_BUTTON_OFFSET
        return listOf(PadBits.X to (0f to -d), PadBits.A to (d to 0f), PadBits.B to (0f to d), PadBits.Y to (-d to 0f))
    }
}

data class TouchPoint(val id: Long, val x: Float, val y: Float)

/** What the fingers are doing right now. */
data class TouchState(
    val buttons: Int = 0,
    val rewindHeld: Boolean = false,
    /** Controls that a finger landed on in this update (for haptics and tap actions). */
    val newlyPressed: Set<ControlId> = emptySet(),
    /** Every control currently being touched (for drawing pressed states). */
    val active: Set<ControlId> = emptySet(),
)

/**
 * Turns raw multi-touch pointers into SNES buttons.
 *
 * Each finger belongs to the control it first landed on for as long as it stays down, so a
 * thumb can slide around the D-pad (all 8 directions) or across the face diamond without
 * dropping input, even if it drifts a little outside the drawn control.
 */
class TouchResolver(var geometry: TouchGeometry, var diagonalAssist: Boolean = true) {
    private val owners = HashMap<Long, ControlId>()
    private var lastButtonsByControl = emptyMap<ControlId, Int>()

    /**
     * Toggle mode for L / R: a tap holds the button down until the next tap (for games that
     * need a shoulder held while both thumbs are busy, e.g. aiming in Super Metroid).
     */
    var toggleShoulders: Boolean = false
        set(value) {
            field = value
            if (!value) latched = 0
        }
    private var latched = 0

    /** [pointers] = every finger currently down. Fingers missing from the list were lifted. */
    fun update(pointers: List<TouchPoint>): TouchState {
        val newly = mutableSetOf<ControlId>()
        val ids = pointers.mapTo(HashSet()) { it.id }
        owners.keys.retainAll(ids)
        for (p in pointers) {
            if (p.id !in owners) {
                val hit = geometry.hit(p.x, p.y) ?: continue
                owners[p.id] = hit
                newly += hit
                if (toggleShoulders) {
                    if (hit == ControlId.L) latched = latched xor PadBits.L
                    if (hit == ControlId.R) latched = latched xor PadBits.R
                }
            }
        }

        var buttons = 0
        var rewind = false
        val perControl = HashMap<ControlId, Int>()
        for (p in pointers) {
            val id = owners[p.id] ?: continue
            val box = geometry.box(id) ?: continue
            val bits = when (id) {
                ControlId.DPAD -> PadMath.dpad(p.x - box.centerX, p.y - box.centerY, box.width / 2f, diagonalAssist)
                ControlId.FACE -> PadMath.face(p.x - box.centerX, p.y - box.centerY, box.width)
                ControlId.L -> PadBits.L
                ControlId.R -> PadBits.R
                ControlId.SELECT -> PadBits.SELECT
                ControlId.START -> PadBits.START
                ControlId.REWIND -> { rewind = true; 0 }
                ControlId.FAST_FORWARD, ControlId.MENU -> 0
            }
            buttons = buttons or bits
            perControl[id] = (perControl[id] ?: 0) or bits
        }
        // A finger sliding onto a new face button / D-pad direction also counts as "newly
        // pressed" (subtle haptic tick when rolling B -> Y+B).
        for ((id, bits) in perControl) {
            val before = lastButtonsByControl[id] ?: 0
            if (bits and before.inv() != 0) newly += id
        }
        lastButtonsByControl = perControl
        if (toggleShoulders) buttons = (buttons and SHOULDERS.inv()) or latched
        return TouchState(buttons, rewind, newly, owners.values.toSet())
    }

    /** True if finger [id] belongs to a touch control. */
    fun owns(id: Long): Boolean = id in owners

    /** Fingers lifted (e.g. a menu opened). Latched L / R stay latched. */
    fun reset() {
        owners.clear()
        lastButtonsByControl = emptyMap()
    }

    private companion object {
        const val SHOULDERS = PadBits.L or PadBits.R
    }
}
