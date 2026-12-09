package com.quillandcell.bitden.rom

/** File types the app opens. Everything is Bring-Your-Own-File: nothing is ever bundled. */
object RomFormats {
    /** .fig and .swc are old copier dumps (same data, maybe with a 512-byte header bsnes skips). */
    val ROM_EXTENSIONS = setOf("sfc", "smc", "fig", "swc")
    val ARCHIVE_EXTENSIONS = setOf("zip", "7z")

    /** Largest real SNES game is 6 MB (Tales of Phantasia, Star Ocean); 16 MB leaves headroom. */
    const val MAX_ROM_BYTES = 16 * 1024 * 1024

    /** A .7z is read into memory to be opened (it needs random access); one game per archive is the norm. */
    const val MAX_7Z_BYTES = 64 * 1024 * 1024

    /** Memory the 7z decoder may use (its dictionary). 7-Zip's "Ultra" setting needs 64 MB. */
    const val MAX_7Z_DECODER_KB = 192 * 1024

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()
    fun isRom(name: String) = extensionOf(name) in ROM_EXTENSIONS
    fun isSupported(name: String) = extensionOf(name).let { it in ROM_EXTENSIONS || it in ARCHIVE_EXTENSIONS }
}
