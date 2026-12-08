package com.quillandcell.bitden.rom

/** File types the app opens. Everything is Bring-Your-Own-File: nothing is ever bundled. */
object RomFormats {
    val ROM_EXTENSIONS = setOf("sfc", "smc")
    val ARCHIVE_EXTENSIONS = setOf("zip")

    /** Largest real SNES game is 6 MB (Tales of Phantasia, Star Ocean); 16 MB leaves headroom. */
    const val MAX_ROM_BYTES = 16 * 1024 * 1024

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()
    fun isRom(name: String) = extensionOf(name) in ROM_EXTENSIONS
    fun isSupported(name: String) = extensionOf(name).let { it in ROM_EXTENSIONS || it in ARCHIVE_EXTENSIONS }
}
