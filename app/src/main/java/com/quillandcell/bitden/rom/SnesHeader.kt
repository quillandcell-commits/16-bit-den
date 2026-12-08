package com.quillandcell.bitden.rom

import java.util.zip.CRC32

/**
 * Reads the internal header every SNES cartridge carries (title, memory map, enhancement chip,
 * ROM/SRAM size, region, checksum). Pure Kotlin, no Android: unit-tested on the JVM.
 *
 * The header sits at a different place for each memory map, so all candidates are scored and
 * the most plausible one wins (the same idea bsnes and other emulators use).
 */
data class SnesHeader(
    val title: String,
    val mapMode: MapMode,
    val fastRom: Boolean,
    val chip: Chip,
    val hasBattery: Boolean,
    val romSizeBytes: Int,
    val sramSizeBytes: Int,
    val region: Region,
    val version: Int,
    val checksum: Int,
    val checksumComplement: Int,
    val checksumValid: Boolean,
    val hasCopierHeader: Boolean,
    val crc32: Long,
) {
    enum class MapMode(val label: String) { LOROM("LoROM"), HIROM("HiROM"), EXHIROM("ExHiROM"), SA1("SA-1"), SDD1("S-DD1"), SPC7110("SPC7110"), UNKNOWN("Unknown") }

    enum class Chip(val label: String) {
        NONE("None"), DSP("DSP"), SUPER_FX("Super FX"), OBC1("OBC1"), SA1("SA-1"), SDD1("S-DD1"),
        SRTC("S-RTC"), SPC7110("SPC7110"), ST01X("ST010/ST011"), ST018("ST018"), CX4("CX4"),
        OTHER("Other")
    }

    enum class Region(val label: String, val isPal: Boolean) {
        JAPAN("Japan", false), NORTH_AMERICA("North America", false), EUROPE("Europe", true),
        SCANDINAVIA("Scandinavia", true), FRANCE("France", true), NETHERLANDS("Netherlands", true),
        SPAIN("Spain", true), GERMANY("Germany", true), ITALY("Italy", true), CHINA("China", true),
        KOREA("Korea", false), CANADA("Canada", false), BRAZIL("Brazil", false),
        AUSTRALIA("Australia", true), OTHER("Other", false)
    }

    /** True if the game needs an enhancement chip (Super FX, SA-1, CX4, DSP-1 ...). */
    val usesEnhancementChip: Boolean get() = chip != Chip.NONE

    companion object {
        private const val COPIER_HEADER = 512
        private val CANDIDATES = intArrayOf(0x7FC0, 0xFFC0, 0x40FFC0)

        /** Returns null if [data] is too small or nothing looks like a header. */
        fun parse(data: ByteArray): SnesHeader? {
            val copier = data.size % 1024 == COPIER_HEADER
            val rom = if (copier) data.copyOfRange(COPIER_HEADER, data.size) else data
            if (rom.size < 0x8000) return null

            val best = CANDIDATES
                .filter { it + 0x40 <= rom.size }
                .maxByOrNull { score(rom, it) } ?: return null
            if (score(rom, best) < 0) return null
            return decode(rom, best, copier)
        }

        private fun u8(rom: ByteArray, i: Int) = rom[i].toInt() and 0xFF
        private fun u16(rom: ByteArray, i: Int) = u8(rom, i) or (u8(rom, i + 1) shl 8)

        /** Higher = more likely to be the real header at [base] (= $xxFFC0 equivalent). */
        internal fun score(rom: ByteArray, base: Int): Int {
            var score = 0
            val mapByte = u8(rom, base + 0x15)
            val map = mapByte and 0x2F  // ignore the FastROM bit
            val resetVector = u16(rom, base + 0x3C)
            val checksum = u16(rom, base + 0x1E)
            val complement = u16(rom, base + 0x1C)

            if (checksum + complement == 0xFFFF) score += 4
            when (base) {
                0x7FC0 -> if (map == 0x20 || map == 0x23 || map == 0x22) score += 2
                0xFFC0 -> if (map == 0x21 || map == 0x2A || map == 0x23 && rom.size > 0x200000) score += 2
                0x40FFC0 -> if (map == 0x25) score += 3
            }
            if (resetVector >= 0x8000) score += 1 else score -= 4
            // The first instruction at reset is usually SEI / CLC / SEP / REP / JMP / JML.
            val resetOffset = when (base) {
                0x7FC0 -> resetVector - 0x8000
                0xFFC0 -> resetVector
                else -> 0x400000 + resetVector
            }
            if (resetOffset in rom.indices) {
                when (u8(rom, resetOffset)) {
                    0x78, 0x18, 0xE2, 0xC2, 0x4C, 0x5C, 0x9C -> score += 2
                    0x00, 0xFF, 0xDB -> score -= 2  // BRK / SBC long / STP: not a real entry point
                }
            }
            val title = rom.copyOfRange(base, base + 21)
            score += if (title.all { (it.toInt() and 0xFF) in 0x20..0x7E || (it.toInt() and 0xFF) >= 0xA0 }) 1 else -1
            val romSizeByte = u8(rom, base + 0x17)
            if (romSizeByte in 0x07..0x0D) score += 1
            return score
        }

        private fun decode(rom: ByteArray, base: Int, copier: Boolean): SnesHeader {
            val mapByte = u8(rom, base + 0x15)
            val cartType = u8(rom, base + 0x16)
            val romSizeByte = u8(rom, base + 0x17)
            val sramSizeByte = u8(rom, base + 0x18)
            val regionByte = u8(rom, base + 0x19)
            val checksum = u16(rom, base + 0x1E)
            val complement = u16(rom, base + 0x1C)

            val title = String(rom.copyOfRange(base, base + 21), Charsets.ISO_8859_1)
                .map { if (it.code in 0x20..0x7E) it else ' ' }
                .joinToString("").trim().replace(Regex(" {2,}"), " ")

            val chip = decodeChip(rom, base, cartType)
            val mapMode = when {
                base == 0x40FFC0 -> MapMode.EXHIROM
                chip == Chip.SA1 -> MapMode.SA1
                chip == Chip.SDD1 -> MapMode.SDD1
                chip == Chip.SPC7110 -> MapMode.SPC7110
                base == 0xFFC0 -> MapMode.HIROM
                base == 0x7FC0 -> MapMode.LOROM
                else -> MapMode.UNKNOWN
            }
            val lowNibble = cartType and 0x0F
            val hasBattery = lowNibble == 0x02 || lowNibble == 0x05 || lowNibble == 0x06 || lowNibble == 0x09 || lowNibble == 0x0A

            return SnesHeader(
                title = title,
                mapMode = mapMode,
                fastRom = mapByte and 0x10 != 0,
                chip = chip,
                hasBattery = hasBattery,
                romSizeBytes = if (romSizeByte in 1..0x0E) 1024 shl romSizeByte else rom.size,
                sramSizeBytes = if (sramSizeByte in 1..0x0C) 1024 shl sramSizeByte else 0,
                region = decodeRegion(regionByte),
                version = u8(rom, base + 0x1B),
                checksum = checksum,
                checksumComplement = complement,
                checksumValid = checksum + complement == 0xFFFF && checksum == computeChecksum(rom),
                hasCopierHeader = copier,
                crc32 = CRC32().apply { update(rom) }.value,
            )
        }

        private fun decodeChip(rom: ByteArray, base: Int, cartType: Int): Chip {
            if (cartType and 0x0F < 0x03) return Chip.NONE  // ROM, ROM+RAM, ROM+RAM+battery
            return when (cartType shr 4) {
                0x0 -> Chip.DSP
                0x1 -> Chip.SUPER_FX
                0x2 -> Chip.OBC1
                0x3 -> Chip.SA1
                0x4 -> Chip.SDD1
                0x5 -> Chip.SRTC
                0xE -> Chip.OTHER
                0xF -> when (u8(rom, base - 1)) {  // extended chip id at $xxFFBF
                    0x00 -> Chip.SPC7110
                    0x01 -> Chip.ST01X
                    0x02 -> Chip.ST018
                    0x10 -> Chip.CX4
                    else -> Chip.OTHER
                }
                else -> Chip.OTHER
            }
        }

        private fun decodeRegion(b: Int): Region = when (b) {
            0x00 -> Region.JAPAN
            0x01 -> Region.NORTH_AMERICA
            0x02 -> Region.EUROPE
            0x03 -> Region.SCANDINAVIA
            0x06 -> Region.FRANCE
            0x07 -> Region.NETHERLANDS
            0x08 -> Region.SPAIN
            0x09 -> Region.GERMANY
            0x0A -> Region.ITALY
            0x0B -> Region.CHINA
            0x0D -> Region.KOREA
            0x0F -> Region.CANADA
            0x10 -> Region.BRAZIL
            0x11 -> Region.AUSTRALIA
            else -> Region.OTHER
        }

        /**
         * The standard SNES checksum: 16-bit sum of every byte. ROMs whose size isn't a power of
         * two are summed as if the last part were mirrored up to the next power of two.
         */
        internal fun computeChecksum(rom: ByteArray): Int {
            if (rom.isEmpty()) return 0
            var pow = 1
            while (pow * 2 <= rom.size) pow *= 2
            var sum = 0L
            for (i in 0 until pow) sum += rom[i].toInt() and 0xFF
            val rest = rom.size - pow
            if (rest > 0) {
                var restSum = 0L
                for (i in pow until rom.size) restSum += rom[i].toInt() and 0xFF
                sum += restSum * (pow / rest)
            }
            return (sum and 0xFFFF).toInt()
        }
    }
}
