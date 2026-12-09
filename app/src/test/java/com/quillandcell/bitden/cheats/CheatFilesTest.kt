package com.quillandcell.bitden.cheats

import org.junit.Assert.assertEquals
import org.junit.Test

class CheatFilesTest {
    @Test
    fun retroArchCht() {
        val text = """
            cheats = 3

            cheat0_desc = "Infinite lives"
            cheat0_code = "7E0DBE:09"
            cheat0_enable = true

            cheat1_desc = "Moon jump"
            cheat1_code = "DD32-6DAD+7E0019FF"
            cheat1_enable = false

            cheat2_desc = "Broken"
            cheat2_code = "not a code"
            cheat2_enable = false
        """.trimIndent()
        val r = CheatFiles.parse(text.toByteArray())
        assertEquals(listOf(
            CheatFiles.Entry("Infinite lives", "7E0DBE:09", true),
            CheatFiles.Entry("Moon jump", "DD32-6DAD+7E0019FF", false),
        ), r.entries)
        assertEquals(1, r.skipped)
    }

    @Test
    fun snes9xAndBsnesTextCht() {
        val text = "cheat\n  name: Max money\n  code: 7E0F48:FF\n  code: 7E0F49:FF\n  enable\n\ncheat\n  description: 99 keys\n  code: 7E0DB3=63\n"
        val r = CheatFiles.parse(text.toByteArray())
        assertEquals(listOf(
            CheatFiles.Entry("Max money", "7E0F48:FF+7E0F49:FF", true),
            CheatFiles.Entry("99 keys", "7E0DB3=63", false),
        ), r.entries)
    }

    @Test
    fun oldSnes9xBinaryCht() {
        fun record(enabled: Boolean, value: Int, address: Int, name: String) = ByteArray(28).also { b ->
            b[0] = if (enabled) 0 else 4
            b[1] = value.toByte()
            b[2] = (address and 0xFF).toByte(); b[3] = (address shr 8 and 0xFF).toByte(); b[4] = (address shr 16).toByte()
            name.toByteArray(Charsets.ISO_8859_1).copyInto(b, 8)
        }
        val r = CheatFiles.parse(record(true, 0x09, 0x7E0DBE, "Lives") + record(false, 0xFF, 0x7E0019, ""))
        assertEquals(listOf(
            CheatFiles.Entry("Lives", "7E0DBE:09", true),
            CheatFiles.Entry("7E0019:FF", "7E0019:FF", false),
        ), r.entries)
    }

    @Test
    fun junkIsIgnored() {
        assertEquals(0, CheatFiles.parse("hello world".toByteArray()).entries.size)
        assertEquals(0, CheatFiles.parse(ByteArray(0)).entries.size)
    }
}
