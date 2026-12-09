package com.quillandcell.bitden.cheats

/**
 * Reads cheat files made for other emulators, so people can bring their collections:
 *
 *  * RetroArch `.cht`:   `cheats = 2` / `cheat0_desc = "..."` / `cheat0_code = "..."` / `cheat0_enable = true`
 *  * Snes9x 1.55+ / bsnes text `.cht` / `.bml`:   `cheat` / `  name: ...` (or `description:`) /
 *    `  code: 7E0DBE:09` / `  enable` (or `enabled`)
 *  * Old Snes9x binary `.cht`: 28-byte records (address, value, enabled flag, 20-byte name)
 *
 * Pure Kotlin, unit-tested. Codes are checked with [CheatCodes]; ones it can't use are skipped.
 */
object CheatFiles {

    data class Entry(val description: String, val code: String, val enabled: Boolean)
    data class Result(val entries: List<Entry>, val skipped: Int)

    private const val MAX_ENTRIES = 500

    fun parse(bytes: ByteArray): Result {
        val text = bytes.toString(Charsets.UTF_8)
        val raw = when {
            Regex("(?m)^\\s*cheats\\s*=").containsMatchIn(text) -> retroArch(text)
            Regex("(?m)^cheat\\s*$").containsMatchIn(text) -> bml(text)
            bytes.isNotEmpty() && bytes.size % 28 == 0 -> snes9xBinary(bytes)
            else -> emptyList()
        }
        val ok = raw.take(MAX_ENTRIES).filter { CheatCodes.parse(it.code) is CheatCodes.Result.Valid }
        return Result(ok, raw.size - ok.size)
    }

    private fun retroArch(text: String): List<Entry> {
        val values = HashMap<String, String>()
        for (line in text.lineSequence()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            values[line.substring(0, eq).trim().lowercase()] = line.substring(eq + 1).trim().removeSurrounding("\"")
        }
        val count = values["cheats"]?.toIntOrNull() ?: return emptyList()
        return (0 until count.coerceAtMost(MAX_ENTRIES)).mapNotNull { i ->
            val code = values["cheat${i}_code"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Entry(
                description = values["cheat${i}_desc"]?.takeIf { it.isNotBlank() } ?: code,
                code = code,
                enabled = values["cheat${i}_enable"]?.equals("true", ignoreCase = true) == true,
            )
        }
    }

    private fun bml(text: String): List<Entry> {
        val out = mutableListOf<Entry>()
        var name: String? = null
        var codes = mutableListOf<String>()
        var enabled = false
        fun flush() {
            if (codes.isNotEmpty()) out += Entry(name?.takeIf { it.isNotBlank() } ?: codes.joinToString("+"), codes.joinToString("+"), enabled)
            name = null; codes = mutableListOf(); enabled = false
        }
        for (line in text.lineSequence()) {
            val t = line.trim()
            when {
                line.trimEnd() == "cheat" -> flush()
                t.startsWith("name:") -> name = t.removePrefix("name:").trim()
                t.startsWith("description:") -> name = t.removePrefix("description:").trim()
                t.startsWith("code:") -> codes += t.removePrefix("code:").trim()
                t == "enable" || t == "enabled" -> enabled = true
            }
        }
        flush()
        return out
    }

    private fun snes9xBinary(b: ByteArray): List<Entry> = (0 until b.size / 28).map { i ->
        val r = i * 28
        fun u(k: Int) = b[r + k].toInt() and 0xFF
        val address = u(2) or (u(3) shl 8) or (u(4) shl 16)
        val code = "%06X:%02X".format(address, u(1))
        val name = String(b, r + 8, 20, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
        Entry(name.ifEmpty { code }, code, enabled = u(0) and 4 == 0)
    }
}
