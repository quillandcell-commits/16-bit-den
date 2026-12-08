package com.quillandcell.bitden.cheats

import com.quillandcell.bitden.data.db.CheatFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheatCodesTest {
    private fun valid(input: String) = CheatCodes.parse(input) as CheatCodes.Result.Valid

    @Test
    fun gameGenie() {
        val r = valid("DD32-6DAD")
        assertEquals(listOf("dd32-6dad"), r.codes)
        assertEquals(CheatFormat.GAME_GENIE, r.format)
    }

    @Test
    fun proActionReplayWithOrWithoutColon() {
        assertEquals(listOf("7e0dbe04"), valid("7E0DBE04").codes)
        assertEquals(listOf("7e0dbe04"), valid("7e0dbe:04").codes)
        assertEquals(CheatFormat.PRO_ACTION_REPLAY, valid("7E0DBE:04").format)
    }

    @Test
    fun rawForms() {
        assertEquals(listOf("7e0dbe=04"), valid("7E0DBE=04").codes)
        assertEquals(listOf("7e0dbe=12?04"), valid("7E0DBE=12?04").codes)
    }

    @Test
    fun severalCodesInOneCheatMixedFormatsAreRaw() {
        val r = valid("C2A5-64DD + 7E0DBE04\n7E0DBF:05")
        assertEquals(listOf("c2a5-64dd", "7e0dbe04", "7e0dbf05"), r.codes)
        assertEquals(CheatFormat.RAW, r.format)
        assertEquals(2, valid("7E0DBE04, 7E0DBF05").codes.size)
    }

    @Test
    fun rejectsJunkWithAHelpfulMessage() {
        val r = CheatCodes.parse("ZZZZ-1234")
        assertTrue(r is CheatCodes.Result.Invalid)
        assertTrue((r as CheatCodes.Result.Invalid).message.contains("ZZZZ-1234"))
        assertTrue(CheatCodes.parse("   ") is CheatCodes.Result.Invalid)
        assertTrue(CheatCodes.parse("7E0DBE0") is CheatCodes.Result.Invalid) // 7 digits
    }
}
