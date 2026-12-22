package com.quillandcell.bitden.saves

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.quillandcell.bitden.data.db.GameDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Battery saves (.srm) in and out of the app, through the system file picker (SAF), plus
 * game covers made from the player's own in-game pictures (CoverRepository handles the rest).
 *
 * .srm files are the standard raw battery-RAM dump, so they work with RetroArch, bsnes on PC,
 * flash carts and other emulators.
 */
class SaveFiles(private val context: Context, private val games: GameDao) {

    val saveDir: File get() = File(context.filesDir, "saves").apply { mkdirs() }
    private val coverDir: File get() = File(context.filesDir, "covers").apply { mkdirs() }

    fun srmFile(saveName: String) = File(saveDir, "$saveName.srm")

    fun hasSrm(saveName: String) = srmFile(saveName).let { it.exists() && it.length() > 0 }

    /** Copies the game's .srm to a file the player picked (ACTION_CREATE_DOCUMENT). */
    suspend fun exportSrm(saveName: String, target: Uri) = withContext(Dispatchers.IO) {
        val src = srmFile(saveName)
        if (!src.exists()) throw IOException("This game has no battery save yet")
        context.contentResolver.openOutputStream(target, "wt")?.use { out -> src.inputStream().use { it.copyTo(out) } }
            ?: throw IOException("Couldn't write to that file")
        Unit
    }

    /**
     * Replaces the game's .srm with one the player picked. The old one is kept as .srm.bak.
     * Must not be called while that game is running (the core would overwrite it on exit).
     */
    suspend fun importSrm(saveName: String, source: Uri) = withContext(Dispatchers.IO) {
        // Read at most MAX_SRM + 1 bytes: picking a huge file by mistake can't exhaust memory.
        val bytes = context.contentResolver.openInputStream(source)?.use { readAtMost(it, MAX_SRM + 1) }
            ?: throw IOException("Couldn't read that file")
        if (bytes.isEmpty() || bytes.size > MAX_SRM) throw IOException("That doesn't look like a battery save (.srm) file")
        val dst = srmFile(saveName)
        if (dst.exists()) dst.copyTo(File(saveDir, "$saveName.srm.bak"), overwrite = true)
        val tmp = File(saveDir, "$saveName.srm.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(dst)) {
            tmp.delete()
            throw IOException("Couldn't replace the save")
        }
    }

    /** Every battery save in one .zip (ACTION_CREATE_DOCUMENT target). Returns how many. */
    suspend fun backupAll(target: Uri): Int = withContext(Dispatchers.IO) {
        val files = saveDir.listFiles { f -> f.name.endsWith(".srm") && f.length() > 0 }.orEmpty().sortedBy { it.name }
        if (files.isEmpty()) throw IOException("No battery saves yet")
        context.contentResolver.openOutputStream(target, "wt")?.use { out ->
            ZipOutputStream(out).use { zip ->
                for (f in files) {
                    zip.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } ?: throw IOException("Couldn't write to that file")
        files.size
    }

    /** "Use current frame as cover": saves the picture and points the library at it. */
    suspend fun setCover(gameId: Long, saveName: String, picture: Bitmap) = withContext(Dispatchers.IO) {
        val prefix = "${saveName}_"
        coverDir.listFiles { f -> f.name.startsWith(prefix) }?.forEach { it.delete() }
        // New name every time, so image caches never show the old picture.
        val file = File(coverDir, "$prefix${System.currentTimeMillis()}.png")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        games.setCover(gameId, file.absolutePath)
    }

    suspend fun clearCover(gameId: Long, coverPath: String?) = withContext(Dispatchers.IO) {
        coverPath?.let { File(it).delete() }
        games.setCover(gameId, null)
    }

    companion object {
        /** Largest real SNES battery RAM is 128 KB; 2 MB leaves room for odd dumps. */
        const val MAX_SRM = 2 * 1024 * 1024

        fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (out.size() < limit) {
                val n = input.read(buf, 0, minOf(buf.size, limit - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }
}
