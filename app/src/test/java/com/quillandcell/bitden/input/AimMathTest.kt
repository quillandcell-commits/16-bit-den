package com.quillandcell.bitden.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AimMathTest {
    @Test
    fun scopeCornersAndCentre() {
        assertEquals(-0x7FFF to -0x7FFF, AimMath.scopePoint(0f, 0f, 224))
        assertEquals(0x7FFF to 0x7FFF, AimMath.scopePoint(1f, 1f, 224))
        val (cx, cy) = AimMath.scopePoint(0.5f, 0.5f, 224)
        assertTrue(kotlin.math.abs(cx) <= 1 && kotlin.math.abs(cy) <= 1)
        assertEquals("touches outside the picture clamp to its edge", -0x7FFF to 0x7FFF, AimMath.scopePoint(-0.2f, 1.3f, 224))
    }

    @Test
    fun overscanLinesAreTakenOutOfTheAim() {
        // With 239 lines shown, the 224-line game area starts 7.5 lines down.
        val top = AimMath.scopePoint(0.5f, 7.5f / 239f, 239).second
        assertEquals(-0x7FFF, top)
        val mid = AimMath.scopePoint(0.5f, 0.5f, 239).second
        assertTrue(kotlin.math.abs(mid) <= 1)
    }

    @Test
    fun mouseKeepsFractionsOfSlowDrags() {
        val m = MouseTracker(256f)
        // 1000 px wide picture: 1 px = 0.256 counts; four 1 px moves = 1 count.
        val moves = (1..4).map { m.move(1f, 0f, 1000f).first }
        assertEquals(listOf(0, 0, 0, 1), moves)
        assertEquals(256 to -128, MouseTracker(256f).move(1000f, -500f, 1000f))
        assertEquals(0 to 0, MouseTracker().move(10f, 10f, 0f))
    }
}
