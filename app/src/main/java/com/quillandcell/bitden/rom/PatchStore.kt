package com.quillandcell.bitden.rom

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The patch (fan translation / ROM hack) chosen for each game: one per game, kept as a copy in
 * `files/patches/<gameId>/<name>.<ips|bps|ups>`. Removing it plays the original again; the
 * patched game's saves stay where they are in case it's added back.
 */
class PatchStore(private val context: Context) {

    private fun dir(gameId: Long) = File(context.filesDir, "patches/$gameId")

    /** The game's patch file, or null for the original game. */
    fun active(gameId: Long): File? =
        dir(gameId).listFiles()?.firstOrNull { it.isFile && RomPatcher.isPatch(it.name) }

    /** Copies the patch the user picked. Checks it's really a patch before keeping it. */
    suspend fun set(gameId: Long, source: Uri): File = withContext(Dispatchers.IO) {
        val name = displayName(source) ?: throw IOException("Couldn't read that file's name")
        if (!RomPatcher.isPatch(name)) throw IOException("Pick a .ips, .bps or .ups patch file")
        val bytes = context.contentResolver.openInputStream(source)?.use { readAtMost(it, RomPatcher.MAX_PATCH_BYTES + 1) }
            ?: throw IOException("Couldn't read that file")
        if (bytes.size > RomPatcher.MAX_PATCH_BYTES) throw IOException("That patch is too large")
        val magic = String(bytes.copyOf(minOf(5, bytes.size)), Charsets.ISO_8859_1)
        if (!magic.startsWith("PATCH") && !magic.startsWith("BPS1") && !magic.startsWith("UPS1")) {
            throw IOException("$name isn't an IPS, BPS or UPS patch")
        }
        val d = dir(gameId)
        d.listFiles()?.forEach { it.delete() }
        d.mkdirs()
        val safe = SaveNames.baseName(name) + "." + RomFormats.extensionOf(name)
        File(d, safe).apply { writeBytes(bytes) }
    }

    fun remove(gameId: Long) {
        dir(gameId).deleteRecursively()
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() < limit) {
            val n = input.read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
