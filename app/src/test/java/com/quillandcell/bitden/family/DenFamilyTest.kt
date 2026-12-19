package com.quillandcell.bitden.family

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DenFamilyTest {
    private val self = ThisDen.PACKAGE

    @Test
    fun neverListsItselfAndHidesUnlistedAppsInRelease() {
        assertTrue(DenFamily.siblingsOf(self, showUnlisted = true).none { it.packageName == self })
        assertEquals(DenFamily.apps.size - 1, DenFamily.siblingsOf(self, showUnlisted = true).size)
        assertEquals(DenFamily.apps.filter { it.listed && it.packageName != self }, DenFamily.siblingsOf(self))
    }

    @Test
    fun familyIsConsistent() {
        assertTrue("this app must be in the family", DenFamily.byPackage(self) != null)
        assertEquals(DenFamily.apps.size, DenFamily.apps.map { it.packageName }.toSet().size)
        val allExt = DenFamily.apps.flatMap { it.extensions }
        assertEquals("an extension may belong to one app only", allExt.size, allExt.toSet().size)
        assertTrue(allExt.none { it in setOf("zip", "7z", "bin", "iso", "rar") })
        // Trademark rule: no console brand names in what the family shows.
        val shown = DenFamily.apps.joinToString(" ") { "${it.name} ${it.badge} ${it.tagline}" }.lowercase()
        listOf("nintendo", "snes", "playstation", "sony", "game boy", "nes ").forEach {
            assertFalse("\"$it\" must not appear: $shown", it in shown)
        }
    }

    @Test
    fun findsTheSisterAppForAFile() {
        assertEquals("com.quillandcell.cartridgeden", DenFamily.siblingFor("Quest (USA).GBA", self)?.packageName)
        assertEquals("com.quillandcell.discden", DenFamily.siblingFor("Disc 1.cue", self)?.packageName)
        assertEquals("com.quillandcell.den64", DenFamily.siblingFor("kart.z64", self)?.packageName)
        assertEquals("com.quillandcell.megaden", DenFamily.siblingFor("Sonic.md", self)?.packageName)
        assertEquals("com.quillandcell.eightbitden", DenFamily.siblingFor("Zelda.nes", self)?.packageName)
        assertNull(DenFamily.siblingFor("Chrono.sfc", self)) // our own files
        assertNull(DenFamily.siblingFor("game.zip", self))
        assertNull(DenFamily.siblingFor("README", self))
    }

    @Test
    fun countsRoundTripAndSkipJunk() {
        val counts = mapOf("com.quillandcell.dsden" to 3, "com.quillandcell.cartridgeden" to 14)
        assertEquals(counts, DenFamily.decodeCounts(DenFamily.encodeCounts(counts)))
        assertEquals(emptyMap<String, Int>(), DenFamily.decodeCounts(null))
        assertEquals(mapOf("a" to 2), DenFamily.decodeCounts("a=2;b=x;=4;c=0;;d"))
    }

    @Test
    fun storeLinksNameTheTargetAndTheSender() {
        val ds = DenFamily.byPackage("com.quillandcell.dsden")!!
        assertEquals(
            "market://details?id=com.quillandcell.dsden&referrer=utm_source%3Dbitden%26utm_medium%3Dden_family",
            DenFamily.marketUri(ds, self),
        )
        assertTrue(DenFamily.webUri(ds, self).startsWith("https://play.google.com/store/apps/details?id=com.quillandcell.dsden&"))
    }
}
