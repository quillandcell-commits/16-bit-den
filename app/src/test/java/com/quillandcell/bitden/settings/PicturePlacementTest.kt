package com.quillandcell.bitden.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class PicturePlacementTest {
    @Test
    fun roundTrips() {
        val p = PicturePlacement(75, 0.25f)
        assertEquals(p, PicturePlacement.decode(p.encode(), PicturePlacement.LANDSCAPE_DEFAULT))
    }

    @Test
    fun missingOrJunkFallsBackToDefault() {
        val d = PicturePlacement.PORTRAIT_DEFAULT
        assertEquals(d, PicturePlacement.decode(null, d))
        assertEquals(d, PicturePlacement.decode("", d))
        assertEquals(d, PicturePlacement.decode("big,top", d))
        assertEquals(d, PicturePlacement.decode("80", d))
        assertEquals(d, PicturePlacement.decode("80,NaN", d))
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        assertEquals(PicturePlacement(50, 1f), PicturePlacement.decode("10,4.5", PicturePlacement.LANDSCAPE_DEFAULT))
        assertEquals(PicturePlacement(100, 0f), PicturePlacement.decode("300,-2", PicturePlacement.LANDSCAPE_DEFAULT))
    }

    @Test
    fun defaultsMatchTheOldLayout() {
        // Portrait used to pin the picture to the top; landscape centred it at full size.
        assertEquals(PicturePlacement(100, 0f), PicturePlacement.PORTRAIT_DEFAULT)
        assertEquals(PicturePlacement(100, 0.5f), PicturePlacement.LANDSCAPE_DEFAULT)
    }
}
