package com.quillandcell.bitden.covers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class CoverNamesTest {
    private val index = NoIntroIndex(
        mapOf(
            0x5F7B6627L to "16 BIT XMAS 2011 - Christmas Craze (World)",
            0x11111111L to "Bramble Quest (Japan)",
            0x22222222L to "Bramble Quest (USA)",
            0x33333333L to "Bramble Quest (USA) (Beta)",
            0x44444444L to "Bramble Quest (Europe)",
            0x55555555L to "Tom & Jerry (USA)",
        ),
    )

    @Test fun crcMatchWins() {
        assertEquals("Bramble Quest (Japan)", index.match(0x11111111L, "anything.sfc"))
    }

    @Test fun filenameFallbackPrefersUsaAndSkipsBetas() {
        assertEquals("Bramble Quest (USA)", index.nameForFile("Bramble Quest.sfc"))
        assertEquals("Bramble Quest (USA)", index.nameForFile("bramble_quest [!].smc".replace('_', ' ')))
    }

    @Test fun filenameFallbackFollowsRegionTag() {
        assertEquals("Bramble Quest (Europe)", index.nameForFile("Bramble Quest (E) [!].sfc"))
        assertEquals("Bramble Quest (Japan)", index.nameForFile("Bramble Quest (J).zip"))
    }

    @Test fun ampersandMatchesAnd() {
        assertEquals("Tom & Jerry (USA)", index.nameForFile("Tom and Jerry.sfc"))
    }

    @Test fun unknownGamesSendNothing() {
        assertNull(index.match(0x99999999L, "My own homebrew.sfc"))
        assertNull(index.nameForFile("x.sfc"))
    }

    @Test fun thumbnailNamesFollowLibretroRules() {
        assertEquals("Tom _ Jerry (USA)", CoverNames.thumbnailFileName("Tom & Jerry (USA)"))
        assertEquals("A_ B_ C_ D", CoverNames.thumbnailFileName("A: B? C* D"))
    }

    @Test fun urlIsHttpsGithubAndEncoded() {
        val url = CoverNames.boxArtUrl("16 BIT XMAS 2011 - Christmas Craze (World)")
        assertEquals(
            "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/master/Named_Boxarts/" +
                "16%20BIT%20XMAS%202011%20-%20Christmas%20Craze%20%28World%29.png",
            url,
        )
    }

    @Test fun bundledListLoads() {
        val file = File("src/main/assets/covers/snes_nointro.gzdata")
        val loaded = GZIPInputStream(file.inputStream()).bufferedReader().use { NoIntroIndex.parse(it) }
        assertTrue("list has ${loaded.size} entries", loaded.size > 3000)
        assertEquals("16 BIT XMAS 2011 - Christmas Craze (World)", loaded.nameForCrc(0x5F7B6627L))
    }
}
