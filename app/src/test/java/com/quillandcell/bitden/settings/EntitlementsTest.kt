package com.quillandcell.bitden.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class EntitlementsTest {
    @Test
    fun releaseBuildsIgnoreALeftoverDebugOverride() {
        // A "pretend Free" left over from testing a debug build must not lock a buyer out...
        assertEquals(true, effectivePro(debugOverride = false, allowDebugOverride = false, paidUpfront = false, purchased = true))
        assertEquals(true, effectivePro(debugOverride = false, allowDebugOverride = false, paidUpfront = true, purchased = false))
        // ...and a "pretend Pro" must not unlock anything.
        assertEquals(false, effectivePro(debugOverride = true, allowDebugOverride = false, paidUpfront = false, purchased = false))
    }

    @Test
    fun debugBuildsHonourTheOverride() {
        assertEquals(false, effectivePro(debugOverride = false, allowDebugOverride = true, paidUpfront = true, purchased = true))
        assertEquals(true, effectivePro(debugOverride = true, allowDebugOverride = true, paidUpfront = false, purchased = false))
        assertEquals(true, effectivePro(debugOverride = null, allowDebugOverride = true, paidUpfront = false, purchased = true))
        assertEquals(false, effectivePro(debugOverride = null, allowDebugOverride = true, paidUpfront = false, purchased = false))
    }
}
