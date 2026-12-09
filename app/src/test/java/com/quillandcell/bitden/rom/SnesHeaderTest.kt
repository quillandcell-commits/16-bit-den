package com.quillandcell.bitden.rom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** JVM unit tests for the SNES header parser. Uses synthetic ROMs + our own homebrew test ROM. */
class SnesHeaderTest {

    /** Builds a fake ROM with a valid header at [base] (0x7FC0 LoROM, 0xFFC0 HiROM). */
    private fun fakeRom(
        size: Int,
        base: Int,
        title: String = "TEST GAME",
        map: Int = if (base == 0x7FC0) 0x20 else 0x21,
        cartType: Int = 0x00,
        romSizeByte: Int = 0x09,
        sramSizeByte: Int = 0x00,
        region: Int = 0x01,
        extendedChip: Int? = null,
    ): ByteArray {
        val rom = ByteArray(size) { 0 }
        val resetVector = 0x8000
        // Reset code: SEI at the reset vector's file offset.
        val resetOffset = if (base == 0x7FC0) resetVector - 0x8000 else resetVector
        rom[resetOffset] = 0x78
        title.padEnd(21).toByteArray(Charsets.ISO_8859_1).copyInto(rom, base)
        rom[base + 0x15] = map.toByte()
        rom[base + 0x16] = cartType.toByte()
        rom[base + 0x17] = romSizeByte.toByte()
        rom[base + 0x18] = sramSizeByte.toByte()
        rom[base + 0x19] = region.toByte()
        extendedChip?.let { rom[base - 1] = it.toByte() }
        rom[base + 0x3C] = (resetVector and 0xFF).toByte()
        rom[base + 0x3D] = (resetVector shr 8).toByte()
        // Valid checksum: complement placeholder 0xFFFF + checksum 0, then fix up.
        rom[base + 0x1C] = 0xFF.toByte(); rom[base + 0x1D] = 0xFF.toByte()
        rom[base + 0x1E] = 0; rom[base + 0x1F] = 0
        val sum = SnesHeader.computeChecksum(rom)
        val complement = sum xor 0xFFFF
        rom[base + 0x1C] = (complement and 0xFF).toByte(); rom[base + 0x1D] = (complement shr 8).toByte()
        rom[base + 0x1E] = (sum and 0xFF).toByte(); rom[base + 0x1F] = (sum shr 8).toByte()
        return rom
    }

    @Test
    fun detectsLoRom() {
        val h = SnesHeader.parse(fakeRom(0x80000, 0x7FC0, title = "LOROM ADVENTURE", region = 0x00))
        assertNotNull(h)
        assertEquals("LOROM ADVENTURE", h!!.title)
        assertEquals(SnesHeader.MapMode.LOROM, h.mapMode)
        assertEquals(SnesHeader.Region.JAPAN, h.region)
        assertEquals(512 * 1024, h.romSizeBytes)
        assertTrue(h.checksumValid)
        assertFalse(h.hasCopierHeader)
        assertFalse(h.usesEnhancementChip)
    }

    @Test
    fun detectsHiRomWithBatterySaveAndPalRegion() {
        val h = SnesHeader.parse(
            fakeRom(0x100000, 0xFFC0, title = "HIROM RPG", map = 0x31, cartType = 0x02, romSizeByte = 0x0A, sramSizeByte = 0x03, region = 0x02),
        )!!
        assertEquals(SnesHeader.MapMode.HIROM, h.mapMode)
        assertTrue(h.fastRom)
        assertTrue(h.hasBattery)
        assertEquals(8 * 1024, h.sramSizeBytes)
        assertTrue(h.region.isPal)
        assertTrue(h.checksumValid)
    }

    @Test
    fun recognisesEnhancementChips() {
        val superFx = SnesHeader.parse(fakeRom(0x100000, 0x7FC0, map = 0x20, cartType = 0x15))!!
        assertEquals(SnesHeader.Chip.SUPER_FX, superFx.chip)

        val sa1 = SnesHeader.parse(fakeRom(0x100000, 0x7FC0, map = 0x23, cartType = 0x35))!!
        assertEquals(SnesHeader.Chip.SA1, sa1.chip)
        assertEquals(SnesHeader.MapMode.SA1, sa1.mapMode)

        val dsp = SnesHeader.parse(fakeRom(0x80000, 0x7FC0, cartType = 0x03))!!
        assertEquals(SnesHeader.Chip.DSP, dsp.chip)

        val cx4 = SnesHeader.parse(fakeRom(0x100000, 0x7FC0, cartType = 0xF3, extendedChip = 0x10))!!
        assertEquals(SnesHeader.Chip.CX4, cx4.chip)
        assertTrue(cx4.usesEnhancementChip)
    }

    @Test
    fun skipsCopierHeaderAndKeepsSameCrc() {
        val rom = fakeRom(0x80000, 0x7FC0, title = "COPIED")
        val withCopier = ByteArray(512) + rom
        val plain = SnesHeader.parse(rom)!!
        val copied = SnesHeader.parse(withCopier)!!
        assertTrue(copied.hasCopierHeader)
        assertEquals("COPIED", copied.title)
        assertEquals("CRC must ignore the copier header so saves match", plain.crc32, copied.crc32)
    }

    @Test
    fun detectsBadChecksum() {
        val rom = fakeRom(0x80000, 0x7FC0)
        rom[0x1234] = 0x55 // corrupt one byte after the checksum was computed
        assertFalse(SnesHeader.parse(rom)!!.checksumValid)
    }

    @Test
    fun checksumMirrorsNonPowerOfTwoRoms() {
        // 1.5 MB ROM: last 512 KB counts twice.
        val rom = ByteArray(0x180000) { 1 }
        val expected = (0x100000 + 0x80000 * 2) and 0xFFFF
        assertEquals(expected, SnesHeader.computeChecksum(rom))
    }

    @Test
    fun rejectsTinyFiles() {
        assertNull(SnesHeader.parse(ByteArray(1000)))
    }

    @Test
    fun parsesOurHomebrewTestRom() {
        // Unit tests run with the module folder (app/) as working directory.
        val file = File("src/main/assets/testrom/den_test_pattern.sfc")
        val h = SnesHeader.parse(file.readBytes())!!
        assertEquals("DEN TEST PATTERN", h.title)
        assertEquals(SnesHeader.MapMode.LOROM, h.mapMode)
        assertEquals(SnesHeader.Region.NORTH_AMERICA, h.region)
        assertEquals(128 * 1024, h.romSizeBytes)
        assertEquals(2 * 1024, h.sramSizeBytes)
        assertTrue(h.hasBattery)
        assertTrue(h.checksumValid)
    }

    @Test
    fun recognisesSupportedFileTypes() {
        assertTrue(RomFormats.isSupported("game.ZIP"))
        assertTrue(RomFormats.isSupported("game.smc"))
        assertTrue(RomFormats.isSupported("game.7z"))
        assertFalse(RomFormats.isSupported("game.rar"))
    }
}
