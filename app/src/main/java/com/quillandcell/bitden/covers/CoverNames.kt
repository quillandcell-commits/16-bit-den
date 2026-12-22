package com.quillandcell.bitden.covers

import java.io.BufferedReader
import java.net.URLEncoder

/**
 * Which box-art picture belongs to a game, worked out on the phone with no network at all.
 *
 * The built-in list (assets/covers/snes_nointro.gzdata) maps the CRC32 of each known cartridge
 * dump to its No-Intro name, from libretro-database (CC BY-SA 4.0). libretro-thumbnails names its
 * pictures after those same No-Intro names, so the CRC (already computed by the library scanner)
 * gives the picture's file name directly. When the CRC isn't in the list (a hack, an overdump, a
 * header the scanner didn't strip), the cleaned-up file name is matched against the list instead.
 *
 * Only names that are in the built-in list are ever put in a download URL, never the player's own
 * file or folder names.
 */
class NoIntroIndex(private val byCrc: Map<Long, String>) {

    private val byKey: Map<String, List<String>> = byCrc.values.distinct().groupBy { key(it) }

    val size: Int get() = byCrc.size

    fun nameForCrc(crc32: Long): String? = byCrc[crc32 and 0xFFFFFFFFL]

    /** "Super Bramble (U) [!].sfc" → the best No-Intro name with the same title, or null. */
    fun nameForFile(fileName: String): String? {
        val stem = if ('.' in fileName) fileName.substringBeforeLast('.') else fileName
        val k = key(stem)
        if (k.length < 2) return null
        val candidates = byKey[k] ?: return null
        val hint = regionHint(stem)
        return candidates.minWithOrNull(compareBy<String>({ rank(it, hint) }, { it.length }, { it }))
    }

    /** CRC first, then the file name. Null when the game isn't in the list. */
    fun match(crc32: Long, fileName: String): String? = nameForCrc(crc32) ?: nameForFile(fileName)

    companion object {
        /** Lines "CRC32HEX<TAB>No-Intro name"; lines starting with # are comments. */
        fun parse(reader: BufferedReader): NoIntroIndex {
            val map = HashMap<Long, String>(4096)
            reader.forEachLine { line ->
                if (line.isEmpty() || line[0] == '#') return@forEachLine
                val tab = line.indexOf('\t')
                if (tab != 8) return@forEachLine
                val crc = line.substring(0, 8).toLongOrNull(16) ?: return@forEachLine
                map[crc] = line.substring(tab + 1)
            }
            return NoIntroIndex(map)
        }

        /** Title without (tags) / [tags], lower case, letters and digits only. */
        fun key(name: String): String =
            name.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "")
                .lowercase()
                .replace("&", "and")
                .filter { it.isLetterOrDigit() }

        private fun regionHint(stem: String): String? {
            val tags = Regex("[(\\[]([^)\\]]*)[)\\]]").findAll(stem).map { it.groupValues[1].lowercase() }.toList()
            for (t in tags) {
                when {
                    t == "u" || "usa" in t || t == "us" -> return "USA"
                    t == "e" || "europe" in t || t == "eu" -> return "Europe"
                    t == "j" || "japan" in t || t == "jp" -> return "Japan"
                    "world" in t -> return "World"
                }
            }
            return null
        }

        private val PREFERRED = listOf("USA", "World", "Europe", "Japan")
        private val UNWANTED = listOf("(Beta", "(Proto", "(Demo", "(Sample", "(Pirate", "(Kiosk", "(Rev")

        private fun rank(name: String, hint: String?): Int {
            var r = 0
            if (UNWANTED.any { name.contains(it) }) r += 100
            val region = PREFERRED.indexOfFirst { name.contains("($it") || name.contains(", $it") }
            r += if (region < 0) 10 else region
            if (hint != null && !name.contains(hint)) r += 20
            return r
        }
    }
}

/** libretro-thumbnails naming rules and the one URL shape the app ever requests. */
object CoverNames {
    /** Box art for this system in the libretro-thumbnails collection, served by GitHub over HTTPS. */
    const val BASE_URL =
        "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/master/Named_Boxarts/"

    /** libretro replaces these characters with '_' in thumbnail file names. */
    private val ILLEGAL = Regex("[&*/:`<>?\\\\|\"]")

    fun thumbnailFileName(noIntroName: String): String = ILLEGAL.replace(noIntroName, "_")

    fun boxArtUrl(noIntroName: String): String =
        BASE_URL + URLEncoder.encode(thumbnailFileName(noIntroName), "UTF-8").replace("+", "%20") + ".png"
}
