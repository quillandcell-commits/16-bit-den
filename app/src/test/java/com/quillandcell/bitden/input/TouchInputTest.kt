package com.quillandcell.bitden.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class TouchInputTest {

    // ---------------------------------------------------------------- D-pad ------------------
    private fun dpadAt(angleDeg: Double, assist: Boolean, distance: Float = 60f): Int {
        val rad = Math.toRadians(angleDeg)
        return PadMath.dpad((cos(rad) * distance).toFloat(), (sin(rad) * distance).toFloat(), 75f, assist)
    }

    @Test
    fun dpadEightWays() {
        assertEquals(PadBits.RIGHT, dpadAt(0.0, false))
        assertEquals(PadBits.DOWN, dpadAt(90.0, false))
        assertEquals(PadBits.LEFT, dpadAt(180.0, false))
        assertEquals(PadBits.UP, dpadAt(270.0, false))
        assertEquals(PadBits.RIGHT or PadBits.DOWN, dpadAt(45.0, false))
        assertEquals(PadBits.LEFT or PadBits.UP, dpadAt(225.0, false))
        assertEquals(PadBits.RIGHT or PadBits.UP, dpadAt(-45.0, false))
    }

    @Test
    fun dpadDeadZoneInTheMiddle() {
        assertEquals(0, PadMath.dpad(5f, 5f, 75f, diagonalAssist = true))
    }

    @Test
    fun diagonalAssistWidensDiagonals() {
        // 20 degrees below "right": plain right without assist, down-right with assist.
        assertEquals(PadBits.RIGHT, dpadAt(20.0, assist = false))
        assertEquals(PadBits.RIGHT or PadBits.DOWN, dpadAt(20.0, assist = true))
        // Straight directions still work with assist.
        assertEquals(PadBits.RIGHT, dpadAt(10.0, assist = true))
        assertEquals(PadBits.UP, dpadAt(270.0 + 12, assist = true))
    }

    // ---------------------------------------------------------------- face diamond -----------
    private val size = 200f
    private val d = size * PadMath.FACE_BUTTON_OFFSET

    @Test
    fun eachFaceButtonOnItsOwn() {
        assertEquals(PadBits.X, PadMath.face(0f, -d, size))
        assertEquals(PadBits.A, PadMath.face(d, 0f, size))
        assertEquals(PadBits.B, PadMath.face(0f, d, size))
        assertEquals(PadBits.Y, PadMath.face(-d, 0f, size))
        assertEquals("centre of the diamond presses nothing", 0, PadMath.face(0f, 0f, size))
    }

    @Test
    fun rollZonesPressNeighboursTogether() {
        // Between B (bottom) and Y (left): run + jump in Super Mario World.
        assertEquals(PadBits.B or PadBits.Y, PadMath.face(-d / 2, d / 2, size))
        // Between B and A.
        assertEquals(PadBits.B or PadBits.A, PadMath.face(d / 2, d / 2, size))
        // Opposite buttons can never both be pressed by one thumb.
        for (x in -100..100 step 5) for (y in -100..100 step 5) {
            val m = PadMath.face(x.toFloat(), y.toFloat(), size)
            assertFalse(m and PadBits.A != 0 && m and PadBits.Y != 0)
            assertFalse(m and PadBits.X != 0 && m and PadBits.B != 0)
        }
    }

    // ---------------------------------------------------------------- resolver ----------------
    private fun geometry(layout: TouchLayout = TouchLayout.LANDSCAPE_DEFAULT) =
        TouchGeometry(2400f, 1080f, density = 2.75f, layout = layout)

    @Test
    fun thumbSlidesAcrossTheDiamondFromBToYPlusBToY() {
        val g = geometry()
        val face = g.box(ControlId.FACE)!!
        val r = TouchResolver(g)
        val dd = face.width * PadMath.FACE_BUTTON_OFFSET
        val s1 = r.update(listOf(TouchPoint(1, face.centerX, face.centerY + dd)))          // on B
        assertEquals(PadBits.B, s1.buttons)
        assertTrue(ControlId.FACE in s1.newlyPressed)
        val s2 = r.update(listOf(TouchPoint(1, face.centerX - dd / 2, face.centerY + dd / 2))) // roll
        assertEquals(PadBits.B or PadBits.Y, s2.buttons)
        assertTrue("rolling onto Y should tick", ControlId.FACE in s2.newlyPressed)
        val s3 = r.update(listOf(TouchPoint(1, face.centerX - dd, face.centerY)))          // on Y
        assertEquals(PadBits.Y, s3.buttons)
        assertEquals(0, r.update(emptyList()).buttons)
    }

    @Test
    fun toggleShouldersLatchUntilTappedAgain() {
        val g = geometry()
        val rBox = g.box(ControlId.R)!!
        val dpad = g.box(ControlId.DPAD)!!
        val r = TouchResolver(g).apply { toggleShoulders = true }
        assertEquals(PadBits.R, r.update(listOf(TouchPoint(1, rBox.centerX, rBox.centerY))).buttons)
        assertEquals("R stays held after the finger lifts", PadBits.R, r.update(emptyList()).buttons)
        val withDpad = r.update(listOf(TouchPoint(2, dpad.centerX + dpad.width * 0.4f, dpad.centerY)))
        assertEquals(PadBits.R or PadBits.RIGHT, withDpad.buttons)
        r.update(emptyList())
        r.update(listOf(TouchPoint(3, rBox.centerX, rBox.centerY)))            // second tap
        assertEquals("second tap lets go", 0, r.update(emptyList()).buttons)
        // Turning the option off releases a latched button.
        r.update(listOf(TouchPoint(4, rBox.centerX, rBox.centerY)))
        r.update(emptyList())
        r.toggleShoulders = false
        assertEquals(0, r.update(emptyList()).buttons)
        // Without toggle mode, L / R are plain hold buttons.
        assertEquals(PadBits.R, r.update(listOf(TouchPoint(5, rBox.centerX, rBox.centerY))).buttons)
        assertEquals(0, r.update(emptyList()).buttons)
    }

    @Test
    fun twoThumbsAndOwnershipSurviveDrifting() {
        val g = geometry()
        val dpad = g.box(ControlId.DPAD)!!
        val face = g.box(ControlId.FACE)!!
        val r = TouchResolver(g)
        val dd = face.width * PadMath.FACE_BUTTON_OFFSET
        r.update(listOf(TouchPoint(1, dpad.centerX + dpad.width * 0.4f, dpad.centerY)))
        val both = r.update(
            listOf(
                // Left thumb drifted well outside the drawn D-pad but still means "right".
                TouchPoint(1, dpad.right + dpad.width * 0.3f, dpad.centerY),
                TouchPoint(2, face.centerX + dd, face.centerY),
            ),
        )
        assertEquals(PadBits.RIGHT or PadBits.A, both.buttons)
    }

    @Test
    fun rewindHoldAndTapButtons() {
        val g = geometry()
        val rw = g.box(ControlId.REWIND)!!
        val menu = g.box(ControlId.MENU)!!
        val r = TouchResolver(g)
        val s = r.update(listOf(TouchPoint(7, rw.centerX, rw.centerY), TouchPoint(8, menu.centerX, menu.centerY)))
        assertTrue(s.rewindHeld)
        assertTrue(ControlId.MENU in s.newlyPressed)
        assertFalse(r.update(emptyList()).rewindHeld)
    }

    @Test
    fun emptyScreenAreasDoNothing() {
        val g = geometry()
        assertNull(g.hit(1200f, 540f)) // middle of the picture
        assertEquals(0, TouchResolver(g).update(listOf(TouchPoint(1, 1200f, 540f))).buttons)
    }

    @Test
    fun controlsStayOnScreenAtMaxScale() {
        val layout = TouchLayout.LANDSCAPE_DEFAULT.copy(scale = TouchLayout.MAX_SCALE)
        val g = TouchGeometry(1600f, 720f, 2f, layout)
        for (id in ControlId.entries) {
            val b = g.box(id)!!
            assertTrue("$id off screen", b.left >= -0.01f && b.top >= -0.01f && b.right <= 1600.01f && b.bottom <= 720.01f)
        }
    }

    // ---------------------------------------------------------------- layout storage ---------
    @Test
    fun layoutRoundTripAndBadDataFallsBack() {
        val edited = TouchLayout.PORTRAIT_DEFAULT.moved(ControlId.DPAD, Placement(0.3f, 0.8f)).copy(scale = 1.2f, opacity = 0.4f)
        val pair = LayoutPair(edited, TouchLayout.LANDSCAPE_DEFAULT)
        val back = LayoutPair.decode(pair.encode())
        assertEquals(pair, back)
        assertEquals(LayoutPair.DEFAULT, LayoutPair.decode("garbage"))
        assertEquals(LayoutPair.DEFAULT, LayoutPair.decode(null))
        assertEquals(Placement(1f, 0f), TouchLayout.PORTRAIT_DEFAULT.moved(ControlId.L, Placement(5f, -2f)).placement(ControlId.L))
    }

    // ---------------------------------------------------------------- controller mapping -----
    @Test
    fun controllerMappingDefaultsAndRebinding() {
        val m = ControllerMapping.DEFAULT
        assertEquals(PadAction.A, m.actionFor(ControllerMapping.KEYCODE_BUTTON_B))
        assertEquals(PadAction.REWIND, m.actionFor(ControllerMapping.KEYCODE_BUTTON_L2))
        assertEquals(PadAction.FAST_FORWARD, m.actionFor(ControllerMapping.KEYCODE_BUTTON_R2))
        assertEquals(PadAction.QUICK_SAVE, m.actionFor(ControllerMapping.KEYCODE_BUTTON_THUMBR))
        assertEquals(PadAction.QUICK_LOAD, m.actionFor(ControllerMapping.KEYCODE_BUTTON_THUMBL))
        assertEquals(m, ControllerMapping.decode(m.encode()))

        // Put "A" on the bottom button instead: B loses that key, A loses its old one.
        val swapped = m.bind(PadAction.A, ControllerMapping.KEYCODE_BUTTON_A)
        assertEquals(PadAction.A, swapped.actionFor(ControllerMapping.KEYCODE_BUTTON_A))
        assertNull(swapped.actionFor(ControllerMapping.KEYCODE_BUTTON_B))
        assertEquals(emptyList<Int>(), swapped.keysFor(PadAction.B))

        assertEquals(swapped, ControllerMapping.decode(swapped.encode()))
        assertEquals(ControllerMapping.DEFAULT, ControllerMapping.decode("nonsense"))
    }
}
