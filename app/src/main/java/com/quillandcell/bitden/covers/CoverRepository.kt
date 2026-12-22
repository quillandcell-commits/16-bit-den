package com.quillandcell.bitden.covers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.LruCache
import com.quillandcell.bitden.data.db.GameDao
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.data.library.DocEntry
import com.quillandcell.bitden.settings.GlobalSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Where a game's cover picture came from (the order is the order they're tried in). */
enum class CoverKind {
    /** The player's own choice: "Set cover…" (a photo or file) or "Use this picture as the game's cover". */
    USER,
    /** An image next to the game file, or in a "covers" folder, with the same name. */
    LOCAL,
    /** Box art downloaded from libretro-thumbnails (only when "Download cover art" is on). */
    ONLINE,
}

data class CoverFile(val file: File, val kind: CoverKind)

/** Progress of a cover download pass, for the Cover art dialog. */
data class CoverProgress(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val found: Int = 0)

/**
 * Cover art for the library, in priority order:
 *  1. embedded art: SNES cartridge files carry none, so there is nothing to read;
 *  2. USER: "Set cover…" / in-game picture (files/covers, path in games.cover_path);
 *  3. LOCAL: a same-named .png/.jpg/.webp beside the game or in a "covers" folder, copied (shrunk)
 *     into files/cover-cache/local/<gameId>.jpg by the library scan;
 *  4. ONLINE: libretro-thumbnails box art, files/cover-cache/online/<CRC>.jpg, downloaded once;
 *  5. no file: the library draws a placeholder tile with the title.
 *
 * (USER sits above LOCAL so that the player's explicit choice always wins.)
 * Everything is cached on the device, so the library works fully offline afterwards.
 */
class CoverRepository(
    context: Context,
    private val settings: GlobalSettings,
    private val games: GameDao,
    private val scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val userDir get() = File(app.filesDir, "covers").apply { mkdirs() }
    private val cacheRoot get() = File(app.filesDir, "cover-cache")
    private val localDir get() = File(cacheRoot, "local").apply { mkdirs() }
    private val onlineDir get() = File(cacheRoot, "online").apply { mkdirs() }

    private val _version = MutableStateFlow(0)
    /** Bumped whenever a cover file appears, changes or goes away: the UI reloads pictures. */
    val version: StateFlow<Int> = _version.asStateFlow()

    private val _progress = MutableStateFlow(CoverProgress())
    val progress: StateFlow<CoverProgress> = _progress.asStateFlow()

    private val _promptOpen = MutableStateFlow(!settings.coverPromptAnswered)
    /** The one-time "Download cover art for your games?" question is still unanswered. */
    val promptOpen: StateFlow<Boolean> = _promptOpen.asStateFlow()

    private val _enabled = MutableStateFlow(settings.coverPromptAnswered && settings.coverDownload)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val downloadMutex = Mutex()
    private var downloadJob: Job? = null

    // Gzipped text; not named .gz because the Android build tools unpack .gz assets.
    val index: NoIntroIndex by lazy {
        app.assets.open("covers/snes_nointro.gzdata").use { raw ->
            GZIPInputStream(raw).bufferedReader().use { NoIntroIndex.parse(it) }
        }
    }

    // ------------------------------------------------------------------ settings ------------

    /** The first-launch question. Yes (the default) turns downloads on and starts them. */
    fun answerPrompt(download: Boolean) {
        settings.coverPromptAnswered = true
        _promptOpen.value = false
        setEnabled(download)
    }

    /** The "Download cover art" switch. Off stops any download straight away. */
    fun setEnabled(on: Boolean) {
        settings.coverPromptAnswered = true
        _promptOpen.value = false
        settings.coverDownload = on
        _enabled.value = on
        if (on) downloadMissing(manual = false) else downloadJob?.cancel()
    }

    // ------------------------------------------------------------------ lookup --------------

    fun coverFor(game: GameEntity): CoverFile? {
        game.coverPath?.let { File(it) }?.takeIf { it.isFile }?.let { return CoverFile(it, CoverKind.USER) }
        localFile(game.id).takeIf { it.isFile }?.let { return CoverFile(it, CoverKind.LOCAL) }
        onlineFile(game.crc32).takeIf { it.isFile }?.let { return CoverFile(it, CoverKind.ONLINE) }
        return null
    }

    private fun localFile(gameId: Long) = File(localDir, "$gameId.jpg")
    private fun localMeta(gameId: Long) = File(localDir, "$gameId.src")
    private fun onlineFile(crc: Long) = File(onlineDir, "%08X.jpg".format(crc and 0xFFFFFFFFL))
    private fun onlineMiss(crc: Long) = File(onlineDir, "%08X.none".format(crc and 0xFFFFFFFFL))

    private val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Decodes a cover, shrunk for the library, from a small in-memory cache when possible. */
    suspend fun bitmap(cover: CoverFile): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${cover.file.path}@${cover.file.lastModified()}"
        bitmaps.get(key) ?: decodeSampled(MAX_TILE_PX) { cover.file.inputStream() }?.also { bitmaps.put(key, it) }
    }

    // ------------------------------------------------------------------ local images ---------

    /**
     * After a folder scan: copies each game's same-named image (beside it or in a "covers" folder)
     * into the cache, and forgets local covers of this folder's games that no longer have one.
     * @param found library game id → image file found for it
     */
    suspend fun syncLocalCovers(found: Map<Long, DocEntry>, folderGameIds: Collection<Long>, complete: Boolean) =
        withContext(Dispatchers.IO) {
            var changed = false
            for ((gameId, image) in found) {
                val stamp = "${image.uri}|${image.size}|${image.lastModified}"
                val meta = localMeta(gameId)
                if (localFile(gameId).isFile && meta.isFile && runCatching { meta.readText() }.getOrNull() == stamp) continue
                val bmp = runCatching {
                    decodeSampled(MAX_STORED_PX) { app.contentResolver.openInputStream(Uri.parse(image.uri)) ?: throw IOException() }
                }.getOrNull() ?: continue
                if (saveJpeg(bmp, localFile(gameId))) {
                    meta.writeText(stamp)
                    changed = true
                }
            }
            if (complete) {
                for (id in folderGameIds) {
                    if (id in found) continue
                    if (localFile(id).exists()) {
                        localFile(id).delete(); localMeta(id).delete(); changed = true
                    }
                }
            }
            if (changed) bump()
        }

    // ------------------------------------------------------------------ user choice ----------

    /** "Set cover…": the player's own photo or image file becomes this game's cover. */
    suspend fun setUserCover(game: GameEntity, source: Uri) = withContext(Dispatchers.IO) {
        val bmp = decodeSampled(MAX_STORED_PX) { app.contentResolver.openInputStream(source) ?: throw IOException("Couldn't open that picture") }
            ?: throw IOException("That file isn't a picture")
        val prefix = "${game.saveName}_"
        userDir.listFiles { f -> f.name.startsWith(prefix) }?.forEach { it.delete() }
        // A new name every time, so no cache ever shows the old picture.
        val file = File(userDir, "$prefix${System.currentTimeMillis()}.jpg")
        if (!saveJpeg(bmp, file)) throw IOException("Couldn't save the cover")
        games.setCover(game.id, file.absolutePath)
        bump()
    }

    /** "Reset cover": forgets the player's choice; the automatic cover (or placeholder) returns. */
    suspend fun resetUserCover(game: GameEntity) = withContext(Dispatchers.IO) {
        game.coverPath?.let { File(it).delete() }
        games.setCover(game.id, null)
        bump()
    }

    // ------------------------------------------------------------------ online ---------------

    /**
     * Downloads box art for every game that has no cover yet, one picture at a time, in the
     * background. Automatic passes (after a scan, when switched on) only run on Wi-Fi or another
     * unmetered network; [manual] ("Refresh covers") runs on any connection and also retries
     * games that had no picture last time. Each picture is downloaded once and kept.
     */
    fun downloadMissing(manual: Boolean) {
        if (!_enabled.value) return
        if (manual) downloadJob?.cancel()
        else if (downloadJob?.isActive == true) return
        downloadJob = scope.launch(Dispatchers.IO) {
            downloadMutex.withLock {
                try {
                    downloadPass(manual)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Never crash the app over cover art; the next pass tries again.
                    _progress.value = _progress.value.copy(running = false)
                }
            }
        }
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.downloadPass(manual: Boolean) {
        if (!(if (manual) hasNetwork() else onUnmeteredNetwork())) return
        val all = games.all()
        val todo = all
            .filter { coverFor(it)?.kind != CoverKind.USER && !localFile(it.id).isFile }
            .distinctBy { it.crc32 }
            .filter { !onlineFile(it.crc32).isFile && (manual || !onlineMiss(it.crc32).isFile) }
        _progress.value = CoverProgress(running = todo.isNotEmpty(), total = todo.size)
        var found = 0
        try {
            for ((i, game) in todo.withIndex()) {
                if (!isActive || !_enabled.value) break
                if (!manual && !onUnmeteredNetwork()) break
                val name = index.match(game.crc32, game.fileName)
                if (name == null) {
                    onlineMiss(game.crc32).writeText("")
                } else {
                    val bytes = try {
                        CoverDownloader.fetch(CoverNames.boxArtUrl(name))
                    } catch (e: IOException) {
                        break // offline or the server is busy: try again next time
                    }
                    val bmp = bytes?.let { b -> decodeSampled(MAX_STORED_PX) { b.inputStream() } }
                    if (bmp != null && saveJpeg(bmp, onlineFile(game.crc32))) {
                        onlineMiss(game.crc32).delete()
                        found++
                        bump()
                    } else {
                        onlineMiss(game.crc32).writeText("")
                    }
                }
                _progress.value = CoverProgress(running = true, done = i + 1, total = todo.size, found = found)
            }
        } finally {
            _progress.value = _progress.value.copy(running = false)
        }
    }

    /** "Clear cover cache": deletes downloaded and copied covers (the player's own choices stay). */
    suspend fun clearCache() = withContext(Dispatchers.IO) {
        downloadJob?.cancel()
        cacheRoot.deleteRecursively()
        bitmaps.evictAll()
        _progress.value = CoverProgress()
        bump()
    }

    /** Bytes used by the cover cache (downloaded + copied local covers). */
    suspend fun cacheBytes(): Long = withContext(Dispatchers.IO) {
        cacheRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    // ------------------------------------------------------------------ helpers --------------

    private fun bump() { _version.value++ }

    private fun onUnmeteredNetwork(): Boolean = capabilities()?.let {
        it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    } ?: false

    private fun hasNetwork(): Boolean =
        capabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: false

    private fun capabilities(): NetworkCapabilities? {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return null
        return runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
    }

    private fun saveJpeg(bmp: Bitmap, file: File): Boolean {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        val ok = runCatching { tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) } }.getOrDefault(false)
        return ok && tmp.renameTo(file).also { if (!it) tmp.delete() }
    }

    companion object {
        /** Largest edge kept on disk: plenty for a tablet tile, small for the cache. */
        const val MAX_STORED_PX = 640
        /** Largest edge decoded for a library tile. */
        const val MAX_TILE_PX = 480

        /** Decodes an image, shrunk by powers of two until its longest edge is close to [maxPx]. */
        fun decodeSampled(maxPx: Int, open: () -> InputStream): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = open().use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            val longest = maxOf(bmp.width, bmp.height)
            if (longest <= maxPx) return bmp
            val scale = maxPx.toFloat() / longest
            return Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        }
    }
}
