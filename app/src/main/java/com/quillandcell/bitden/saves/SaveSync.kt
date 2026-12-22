package com.quillandcell.bitden.saves

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.quillandcell.bitden.settings.GlobalSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Save-sync folder: battery saves (.srm) are mirrored to a folder the user picks, e.g. one that
 * Syncthing, FolderSync or a cloud-drive app keeps in step with a PC, Steam Deck or another
 * phone. The app itself never uploads saves: the other app does the syncing.
 *
 *  * Starting a game: if the folder has a newer copy of its save, that copy is used.
 *  * Leaving a game (or switching apps): the save is copied to the folder.
 *  * "Sync now": every save, newest copy wins.
 *
 * A local save that gets replaced is kept as `<name>.srm.bak` first.
 */
class SaveSync(private val context: Context, private val settings: GlobalSettings, private val saveDir: () -> File) {

    data class Result(val pulled: Int, val pushed: Int)

    /** The folder, if one is set and the app still has permission to use it. */
    private fun folder(): DocumentFile? {
        val uri = settings.syncFolder?.let(Uri::parse) ?: return null
        val granted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        if (!granted) return null
        return DocumentFile.fromTreeUri(context, uri)?.takeIf { it.canWrite() }
    }

    fun folderName(): String? = folder()?.name

    suspend fun setFolder(tree: Uri): Result = withContext(Dispatchers.IO) {
        context.contentResolver.takePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        settings.syncFolder?.let(Uri::parse)?.takeIf { it != tree }?.let(::release)
        settings.syncFolder = tree.toString()
        syncAllNow()
    }

    fun clearFolder() {
        settings.syncFolder?.let(Uri::parse)?.let(::release)
        settings.syncFolder = null
    }

    private fun release(uri: Uri) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    /** Before a game starts: take the folder's copy if it is newer and different. */
    suspend fun pull(saveName: String): Boolean = withContext(Dispatchers.IO) {
        val dir = folder() ?: return@withContext false
        runCatching { pullOne(dir, saveName, dir.findFile("$saveName.srm")) }.getOrDefault(false)
    }

    /** After a game stops (or the app goes to the background): copy its save to the folder. */
    suspend fun push(saveName: String): Boolean = withContext(Dispatchers.IO) {
        val dir = folder() ?: return@withContext false
        runCatching { pushOne(dir, saveName, dir.findFile("$saveName.srm")) }.getOrDefault(false)
    }

    /** Both directions for every save: whichever copy is newer wins. */
    suspend fun syncAll(): Result = withContext(Dispatchers.IO) { syncAllNow() }

    private fun syncAllNow(): Result {
        val dir = folder() ?: return Result(0, 0)
        val remote = dir.listFiles().filter { it.isFile && it.name?.endsWith(".srm") == true }.associateBy { it.name!!.removeSuffix(".srm") }
        val local = saveDir().listFiles { f -> f.isFile && f.name.endsWith(".srm") }.orEmpty().associateBy { it.name.removeSuffix(".srm") }
        var pulled = 0
        var pushed = 0
        for (name in remote.keys + local.keys) {
            val r = remote[name]
            val l = local[name]
            runCatching {
                when {
                    l == null || (r != null && r.lastModified() > l.lastModified()) -> if (pullOne(dir, name, r)) pulled++
                    else -> if (pushOne(dir, name, r)) pushed++
                }
            }
        }
        return Result(pulled, pushed)
    }

    private fun pullOne(dir: DocumentFile, name: String, remote: DocumentFile?): Boolean {
        if (remote == null || !remote.isFile) return false
        val local = File(saveDir(), "$name.srm")
        if (local.exists() && remote.lastModified() <= local.lastModified()) return false
        val bytes = context.contentResolver.openInputStream(remote.uri)?.use { SaveFiles.readAtMost(it, SaveFiles.MAX_SRM + 1) } ?: return false
        if (bytes.isEmpty() || bytes.size > SaveFiles.MAX_SRM) return false
        if (local.exists() && local.readBytes().contentEquals(bytes)) {
            local.setLastModified(remote.lastModified())
            return false
        }
        if (local.exists()) local.copyTo(File(saveDir(), "$name.srm.bak"), overwrite = true)
        val tmp = File(saveDir(), "$name.srm.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(local)) { tmp.delete(); return false }
        // Same time stamp on both copies, so the next sync sees them as equal.
        if (remote.lastModified() > 0) local.setLastModified(remote.lastModified())
        return true
    }

    private fun pushOne(dir: DocumentFile, name: String, existing: DocumentFile?): Boolean {
        val local = File(saveDir(), "$name.srm")
        if (!local.exists() || local.length() == 0L) return false
        val bytes = local.readBytes()
        if (existing != null) {
            val same = context.contentResolver.openInputStream(existing.uri)?.use { SaveFiles.readAtMost(it, SaveFiles.MAX_SRM + 1) }
                ?.contentEquals(bytes) == true
            if (same) return false
        }
        val target = existing ?: dir.createFile("application/octet-stream", "$name.srm") ?: return false
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) } ?: return false
        val stamp = DocumentFile.fromSingleUri(context, target.uri)?.lastModified() ?: 0L
        if (stamp > 0) local.setLastModified(stamp)
        return true
    }
}
