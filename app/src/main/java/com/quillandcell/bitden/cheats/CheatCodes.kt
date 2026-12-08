package com.quillandcell.bitden.cheats

import com.quillandcell.bitden.data.db.CheatFormat

/**
 * Checks and normalises SNES cheat codes before they go to the bsnes core, which takes one
 * lowercase code per call. Pure Kotlin, unit-tested.
 *
 * Accepted (case-insensitive, one or more per cheat, separated by + , spaces or new lines):
 *   Game Genie         DD32-6DAD
 *   Pro Action Replay  7E0DBE04   or   7E0DBE:04
 *   Raw                7E0DBE=04   or   7E0DBE=12?04  (address=compare?data)
 */
object CheatCodes {

    sealed interface Result {
        data class Valid(val codes: List<String>, val format: CheatFormat) : Result
        data class Invalid(val message: String) : Result
    }

    private val HEX = Regex("^[0-9a-f]+$")

    fun parse(input: String): Result {
        val tokens = input.lowercase().split(Regex("[+,\\s]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return Result.Invalid("Enter at least one code")
        val codes = mutableListOf<String>()
        val formats = mutableSetOf<CheatFormat>()
        for (token in tokens) {
            val (code, format) = normalise(token)
                ?: return Result.Invalid("“${token.uppercase()}” isn't a Game Genie (XXXX-XXXX) or Pro Action Replay (XXXXXXXX) code")
            codes += code
            formats += format
        }
        return Result.Valid(codes, formats.singleOrNull() ?: CheatFormat.RAW)
    }

    private fun normalise(t: String): Pair<String, CheatFormat>? = when {
        // Game Genie: 4 + 4 hex digits
        t.length == 9 && t[4] == '-' && HEX.matches(t.removeRange(4, 5)) -> t to CheatFormat.GAME_GENIE
        // Pro Action Replay: AAAAAADD
        t.length == 8 && HEX.matches(t) -> t to CheatFormat.PRO_ACTION_REPLAY
        // Pro Action Replay with a colon: AAAAAA:DD
        t.length == 9 && t[6] == ':' && HEX.matches(t.removeRange(6, 7)) -> t.removeRange(6, 7) to CheatFormat.PRO_ACTION_REPLAY
        // Raw address=data
        t.length == 9 && t[6] == '=' && HEX.matches(t.removeRange(6, 7)) -> t to CheatFormat.RAW
        // Raw address=compare?data
        t.length == 12 && t[6] == '=' && t[9] == '?' && HEX.matches(t.substring(0, 6) + t.substring(7, 9) + t.substring(10)) ->
            t to CheatFormat.RAW
        else -> null
    }
}
