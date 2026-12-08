package com.quillandcell.bitden.rom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

class RomPatcherTest {

    private fun rom(size: Int, seed: Int = 7) = ByteArray(size) { ((it * 31 + seed) and 0xFF).toByte() }

    private fun ByteArrayOutputStream.varint(value: Long) {
        var v = value
        while (true) {
            val x = (v and 0x7F).toInt()
            v = v shr 7
            if (v == 0L) { write(0x80 or x); return }
            write(x)
            v--
        }
    }

    private fun ByteArrayOutputStream.le32(v: Long) { for (k in 0..3) write(((v shr (8 * k)) and 0xFF).toInt()) }
    private fun crc(a: ByteArray) = CRC32().apply { update(a) }.value
    private fun withPatchCrc(b: ByteArrayOutputStream): ByteArray { b.le32(crc(b.toByteArray())); return b.toByteArray() }

    // ---- IPS ----
    private fun ips(vararg records: Pair<Int, ByteArray>, rle: Triple<Int, Int, Int>? = null): ByteArray {
        val b = ByteArrayOutputStream()
        b.write("PATCH".toByteArray())
        for ((off, data) in records) {
            b.write(off shr 16); b.write(off shr 8 and 0xFF); b.write(off and 0xFF)
            b.write(data.size shr 8); b.write(data.size and 0xFF); b.write(data)
        }
        rle?.let { (off, count, value) ->
            b.write(off shr 16); b.write(off shr 8 and 0xFF); b.write(off and 0xFF)
            b.write(0); b.write(0); b.write(count shr 8); b.write(count and 0xFF); b.write(value)
        }
        b.write("EOF".toByteArray())
        return b.toByteArray()
    }

    @Test
    fun ipsAppliesRecordsAndRunLengthAndCanGrowTheRom() {
        val r = rom(4096)
        val out = RomPatcher.apply(r, ips(10 to byteArrayOf(1, 2, 3), 5000 to byteArrayOf(9), rle = Triple(100, 4, 0x55)), "t.ips")
        assertEquals(5001, out.size)
        assertEquals(listOf<Byte>(1, 2, 3), out.slice(10..12))
        assertEquals(listOf<Byte>(0x55, 0x55, 0x55, 0x55), out.slice(100..103))
        assertEquals(9.toByte(), out[5000])
        assertEquals(r[0], out[0])
    }

    @Test
    fun ipsIsAppliedToTheHeaderlessRom() {
        val headerless = rom(4096)
        val headered = ByteArray(512) + headerless
        val out = RomPatcher.apply(headered, ips(0 to byteArrayOf(0x42)), "t.ips")
        assertEquals(4096, out.size)
        assertEquals(0x42.toByte(), out[0])
    }

    // ---- BPS ----
    private fun bps(source: ByteArray, target: ByteArray, actions: ByteArrayOutputStream.() -> Unit): ByteArray {
        val b = ByteArrayOutputStream()
        b.write("BPS1".toByteArray())
        b.varint(source.size.toLong()); b.varint(target.size.toLong()); b.varint(0)
        b.actions()
        b.le32(crc(source)); b.le32(crc(target))
        return withPatchCrc(b)
    }

    @Test
    fun bpsAllFourActions() {
        val src = rom(64)
        // target: first 16 bytes from source, 4 new bytes, 8 bytes copied from source[40..47],
        // then the 4 new bytes repeated via TargetCopy.
        val newBytes = byteArrayOf(7, 7, 8, 9)
        val target = src.copyOfRange(0, 16) + newBytes + src.copyOfRange(40, 48) + newBytes
        val patch = bps(src, target) {
            varint(((16 - 1).toLong() shl 2) or 0)               // SourceRead 16
            varint(((4 - 1).toLong() shl 2) or 1); write(newBytes) // TargetRead 4
            varint(((8 - 1).toLong() shl 2) or 2); varint(40L shl 1) // SourceCopy 8 from +40
            varint(((4 - 1).toLong() shl 2) or 3); varint(16L shl 1) // TargetCopy 4 from 16
        }
        assertTrue(target.contentEquals(RomPatcher.apply(src, patch, "t.bps")))
    }

    @Test
    fun bpsChecksTheSourceAndTriesWithAndWithoutACopierHeader() {
        val src = rom(2048)
        val target = rom(2048, seed = 99)
        val patch = bps(src, target) { varint(((2048 - 1).toLong() shl 2) or 1); write(target) }
        assertTrue(target.contentEquals(RomPatcher.apply(ByteArray(512) + src, patch, "t.bps")))
        try {
            RomPatcher.apply(rom(2048, seed = 3), patch, "t.bps")
            throw AssertionError("wrong game accepted")
        } catch (e: RomPatcher.PatchException) {
            assertTrue(e.message!!.contains("different version"))
        }
    }

    @Test
    fun damagedPatchesAreRejectedNotApplied() {
        val src = rom(256)
        val target = rom(256, seed = 1)
        val patch = bps(src, target) { varint(((256 - 1).toLong() shl 2) or 1); write(target) }
        patch[patch.size / 2] = (patch[patch.size / 2] + 1).toByte()
        try { RomPatcher.apply(src, patch, "t.bps"); throw AssertionError("damaged patch accepted") } catch (_: RomPatcher.PatchException) {}
        try { RomPatcher.apply(src, "HELLO".toByteArray(), "t.txt"); throw AssertionError("junk accepted") } catch (_: RomPatcher.PatchException) {}
        try { RomPatcher.apply(src, "PATCH".toByteArray() + byteArrayOf(0, 0, 1), "t.ips"); throw AssertionError("cut IPS accepted") } catch (_: RomPatcher.PatchException) {}
    }

    // ---- UPS ----
    @Test
    fun upsXorsTheDifferences() {
        val src = rom(1024)
        val target = src.copyOf().also { it[5] = 1; it[6] = 2; it[600] = 3 }
        val b = ByteArrayOutputStream()
        b.write("UPS1".toByteArray())
        b.varint(1024); b.varint(1024)
        // run at 5..6, terminator byte at 7; next run at 600, terminator at 601
        b.varint(5); b.write(src[5].toInt() xor 1); b.write(src[6].toInt() xor 2); b.write(0)
        b.varint(600 - 8); b.write(src[600].toInt() xor 3); b.write(0)
        b.le32(crc(src)); b.le32(crc(target))
        val patch = withPatchCrc(b)
        assertTrue(target.contentEquals(RomPatcher.apply(src, patch, "t.ups")))
    }

    @Test
    fun patchedGamesGetTheirOwnSaveName() {
        assertEquals("Chrono Trigger (USA)", RomPatcher.patchedSaveName("Chrono Trigger (USA)", null))
        assertEquals("Chrono Trigger (USA)~Chrono Trigger+ v1.2", RomPatcher.patchedSaveName("Chrono Trigger (USA)", "Chrono Trigger+ v1.2.bps"))
        assertTrue(RomPatcher.isPatch("x.IPS") && RomPatcher.isPatch("y.bps") && !RomPatcher.isPatch("z.sfc"))
    }
}
