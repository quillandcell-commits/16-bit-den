package com.quillandcell.bitden.rom

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** A game copied to app storage, ready for the core (which needs a real file path). */
data class ImportedRom(val file: File, val displayName: String, val header: SnesHeader?)

/**
 * Prepares the single "active" ROM copy the core runs from.
 *
 * bsnes needs a real file path, so the game the user picked (a SAF document, maybe inside a
 * .zip) is copied to `cache/run/<saveName>.sfc`. Only ONE copy ever exists: the folder is
 * emptied before each launch and at app start, so it never grows. The file name is the game's
 * stable save name, which is what makes its battery save `files/saves/<saveName>.srm`.
 */
class RomImporter(private val context: Context) {

    private val runDir: File get() = File(context.cacheDir, "run").apply { mkdirs() }

    /** The startup clean-up runs in the background, so it and a launch must not interleave. */
    private val lock = Any()

    /** Deletes every temporary ROM copy. Call only while no game is running. */
    fun clearRunDir() = synchronized(lock) {
        runDir.listFiles()?.forEach { it.deleteRecursively() }
        Unit
    }

    /** [patch]: a .ips / .bps / .ups applied in memory (the user's file is never changed). */
    suspend fun prepareFromUri(uri: Uri, fileName: String, saveName: String, title: String, patch: File? = null): ImportedRom =
        withContext(Dispatchers.IO) {
            var payload = try {
                context.contentResolver.openInputStream(uri)?.use { RomReader.read(it, fileName) }
            } catch (e: SecurityException) {
                throw IOException("The app no longer has access to $fileName. Add its folder again.", e)
            } ?: throw IOException("$fileName isn't a supported game (or can't be opened)")
            if (patch != null) {
                val patched = RomPatcher.apply(payload.bytes, patch.readBytes(), patch.name)
                payload = RomPayload(payload.romName, patched)
            }
            writeRunCopy(payload, saveName, title)
        }

    /** Our own homebrew test ROM, bundled in assets (the only ROM the app ships). */
    suspend fun prepareFromAsset(assetPath: String, saveName: String, title: String): ImportedRom =
        withContext(Dispatchers.IO) {
            val payload = context.assets.open(assetPath).use { RomReader.read(it, assetPath.substringAfterLast('/')) }
                ?: throw IOException("Missing $assetPath")
            writeRunCopy(payload, saveName, title)
        }

    private fun writeRunCopy(payload: RomPayload, saveName: String, title: String): ImportedRom = synchronized(lock) {
        runDir.listFiles()?.forEach { it.deleteRecursively() }
        val out = File(runDir, "$saveName.sfc")
        out.writeBytes(payload.bytes)
        ImportedRom(out, title, payload.header)
    }
}
