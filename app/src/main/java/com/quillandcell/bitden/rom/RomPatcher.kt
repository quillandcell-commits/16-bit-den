package com.quillandcell.bitden.rom

import java.io.IOException
import java.util.zip.CRC32

/**
 * Soft-patching: applies a fan translation or ROM hack (.ips, .bps or .ups) to the game in
 * memory at launch. The user's own ROM file is never changed.
 *
 * Pure JVM (unit-tested). Patches are made either for "headerless" ROMs (No-Intro, the modern
 * norm) or, rarely, for ROMs with a 512-byte copier header. BPS and UPS carry the source CRC,
 * so both are tried; IPS has no check, so it is applied to the headerless ROM.
 */
object RomPatcher {

    val EXTENSIONS = setOf("ips", "bps", "ups")
    const val MAX_PATCH_BYTES = 16 * 1024 * 1024

    class PatchException(message: String) : IOException(message)

    fun isPatch(fileName: String) = RomFormats.extensionOf(fileName) in EXTENSIONS

    /** Returns the patched ROM. Throws [PatchException] with a message for the user. */
    fun apply(rom: ByteArray, patch: ByteArray, patchName: String): ByteArray {
        val headerless = if (rom.size % 1024 == 512 && rom.size > 512) rom.copyOfRange(512, rom.size) else rom
        return when {
            startsWith(patch, "PATCH") -> ips(headerless, patch)
            startsWith(patch, "BPS1") -> withHeaderFallback(rom, headerless) { bps(it, patch) }
            startsWith(patch, "UPS1") -> withHeaderFallback(rom, headerless) { ups(it, patch) }
            else -> throw PatchException("$patchName isn't an IPS, BPS or UPS patch")
        }
    }

    /**
     * Saves of a patched game are kept apart from the original's (a hack or translation may
     * use battery RAM differently): "Game" + "Translation.bps" -> "Game~Translation".
     */
    fun patchedSaveName(saveName: String, patchFileName: String?): String =
        if (patchFileName == null) saveName else "$saveName~${SaveNames.baseName(patchFileName).take(60)}"

    private inline fun withHeaderFallback(rom: ByteArray, headerless: ByteArray, patch: (ByteArray) -> ByteArray): ByteArray {
        try {
            return patch(headerless)
        } catch (e: SourceMismatch) {
            if (headerless === rom) throw PatchException(e.message!!)
            try {
                return patch(rom)
            } catch (e2: SourceMismatch) {
                throw PatchException(e.message!!)
            }
        }
    }

    private class SourceMismatch : IOException("This patch was made for a different version of the game (the ROM's checksum doesn't match).")

    // ------------------------------------------------------------------------------- IPS ----

    private fun ips(rom: ByteArray, p: ByteArray): ByteArray {
        var out = rom.copyOf()
        var i = 5
        fun need(n: Int) { if (i + n > p.size) throw PatchException("The IPS patch is damaged (it ends too early)") }
        while (true) {
            need(3)
            if (p[i] == 'E'.code.toByte() && p[i + 1] == 'O'.code.toByte() && p[i + 2] == 'F'.code.toByte()) {
                i += 3
                if (i + 3 <= p.size) { // optional truncation size
                    val size = u8(p, i) shl 16 or (u8(p, i + 1) shl 8) or u8(p, i + 2)
                    if (size < out.size) out = out.copyOf(size)
                }
                return out
            }
            val offset = u8(p, i) shl 16 or (u8(p, i + 1) shl 8) or u8(p, i + 2)
            i += 3
            need(2)
            val size = u8(p, i) shl 8 or u8(p, i + 1)
            i += 2
            if (size > 0) {
                need(size)
                out = grow(out, offset + size)
                System.arraycopy(p, i, out, offset, size)
                i += size
            } else { // run-length record
                need(3)
                val count = u8(p, i) shl 8 or u8(p, i + 1)
                val value = p[i + 2]
                i += 3
                out = grow(out, offset + count)
                java.util.Arrays.fill(out, offset, offset + count, value)
            }
        }
    }

    // ------------------------------------------------------------------------------- UPS ----

    private fun ups(rom: ByteArray, p: ByteArray): ByteArray {
        if (p.size < 4 + 12) throw PatchException("The UPS patch is damaged")
        checkPatchCrc(p, "UPS")
        val r = Reader(p, 4, p.size - 12)
        val inSize = r.varint()
        val outSize = r.varint()
        val srcCrc = le32(p, p.size - 12)
        val dstCrc = le32(p, p.size - 8)
        if (rom.size.toLong() != inSize || crc(rom) != srcCrc) throw SourceMismatch()
        if (outSize > RomFormats.MAX_ROM_BYTES) throw PatchException("The UPS patch makes a ROM that is too large")
        val out = rom.copyOf(outSize.toInt())
        var pos = 0L
        while (r.more()) {
            pos += r.varint()
            while (true) {
                val b = r.byte()
                if (b == 0) { pos++; break }
                if (pos < out.size) out[pos.toInt()] = (out[pos.toInt()].toInt() xor b).toByte()
                pos++
            }
        }
        if (crc(out) != dstCrc) throw PatchException("Applying the UPS patch gave the wrong result (damaged patch?)")
        return out
    }

    // ------------------------------------------------------------------------------- BPS ----

    private fun bps(rom: ByteArray, p: ByteArray): ByteArray {
        if (p.size < 4 + 12) throw PatchException("The BPS patch is damaged")
        checkPatchCrc(p, "BPS")
        val r = Reader(p, 4, p.size - 12)
        val srcSize = r.varint()
        val dstSize = r.varint()
        val metaSize = r.varint()
        r.skip(metaSize)
        val srcCrc = le32(p, p.size - 12)
        val dstCrc = le32(p, p.size - 8)
        if (rom.size.toLong() != srcSize || crc(rom) != srcCrc) throw SourceMismatch()
        if (dstSize > RomFormats.MAX_ROM_BYTES) throw PatchException("The BPS patch makes a ROM that is too large")
        val out = ByteArray(dstSize.toInt())
        var outPos = 0
        var srcRel = 0L
        var dstRel = 0L
        fun bad(): Nothing = throw PatchException("The BPS patch is damaged")
        while (r.more()) {
            val data = r.varint()
            val length = ((data shr 2) + 1).toInt()
            if (outPos + length > out.size) bad()
            when ((data and 3).toInt()) {
                0 -> { // SourceRead
                    if (outPos + length > rom.size) bad()
                    System.arraycopy(rom, outPos, out, outPos, length)
                    outPos += length
                }
                1 -> { // TargetRead
                    repeat(length) { out[outPos++] = r.byte().toByte() }
                }
                2 -> { // SourceCopy
                    val d = r.varint()
                    srcRel += (if (d and 1L != 0L) -1 else 1) * (d shr 1)
                    if (srcRel < 0 || srcRel + length > rom.size) bad()
                    System.arraycopy(rom, srcRel.toInt(), out, outPos, length)
                    srcRel += length
                    outPos += length
                }
                else -> { // TargetCopy (may overlap: copy byte by byte)
                    val d = r.varint()
                    dstRel += (if (d and 1L != 0L) -1 else 1) * (d shr 1)
                    if (dstRel < 0 || dstRel >= outPos) bad()
                    repeat(length) { out[outPos++] = out[(dstRel++).toInt()] }
                }
            }
        }
        if (crc(out) != dstCrc) throw PatchException("Applying the BPS patch gave the wrong result (damaged patch?)")
        return out
    }

    // ------------------------------------------------------------------------------- utils --

    private class Reader(val p: ByteArray, var i: Int, val end: Int) {
        fun more() = i < end
        fun byte(): Int {
            if (i >= end) throw PatchException("The patch is damaged (it ends too early)")
            return p[i++].toInt() and 0xFF
        }
        fun skip(n: Long) {
            if (n < 0 || i + n > end) throw PatchException("The patch is damaged")
            i += n.toInt()
        }
        /** The variable-length number format shared by BPS and UPS. */
        fun varint(): Long {
            var data = 0L
            var shift = 1L
            while (true) {
                val x = byte()
                data += (x and 0x7F) * shift
                if (x and 0x80 != 0) return data
                shift = shift shl 7
                data += shift
                if (shift > (1L shl 49)) throw PatchException("The patch is damaged")
            }
        }
    }

    private fun checkPatchCrc(p: ByteArray, kind: String) {
        val c = CRC32().apply { update(p, 0, p.size - 4) }.value
        if (c != le32(p, p.size - 4)) throw PatchException("The $kind patch is damaged (its checksum doesn't match)")
    }

    private fun grow(a: ByteArray, size: Int): ByteArray {
        if (size > RomFormats.MAX_ROM_BYTES) throw PatchException("The IPS patch makes a ROM that is too large")
        return if (size <= a.size) a else a.copyOf(size)
    }

    private fun startsWith(p: ByteArray, magic: String) =
        p.size >= magic.length && magic.indices.all { p[it] == magic[it].code.toByte() }

    private fun u8(a: ByteArray, i: Int) = a[i].toInt() and 0xFF
    private fun le32(a: ByteArray, i: Int): Long =
        (u8(a, i).toLong()) or (u8(a, i + 1).toLong() shl 8) or (u8(a, i + 2).toLong() shl 16) or (u8(a, i + 3).toLong() shl 24)
    fun crc(a: ByteArray): Long = CRC32().apply { update(a) }.value
}
