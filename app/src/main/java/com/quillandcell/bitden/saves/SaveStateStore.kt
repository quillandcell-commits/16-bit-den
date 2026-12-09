package com.quillandcell.bitden.saves

import android.content.Context
import android.graphics.Bitmap
import com.quillandcell.bitden.emu.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** One save-state slot. Slot 0 is the automatic "where you left off" save. */
data class SaveSlot(
    val slot: Int,
    val stateFile: File,
    val thumbnail: File?,
    val savedAt: Long,
) {
    val isAuto get() = slot == AUTO_SLOT

    companion object {
        const val AUTO_SLOT = 0
    }
}

/**
 * Save states on disk: files/states/<saveName>/slot<N>.state (+ slot<N>.png thumbnail).
 *
 * Found by file (not by database row), keyed by the game's stable save name, exactly like its
 * .srm battery save: removing and re-adding a folder never loses them.
 * The native calls block on the emulation thread, so everything here runs on Dispatchers.IO.
 */
class SaveStateStore(private val context: Context) {

    private fun dir(saveName: String) = File(context.filesDir, "states/$saveName")
    private fun stateFile(saveName: String, slot: Int) = File(dir(saveName), "slot$slot.state")
    private fun thumbFile(saveName: String, slot: Int) = File(dir(saveName), "slot$slot.png")

    suspend fun slots(saveName: String): List<SaveSlot> = withContext(Dispatchers.IO) {
        dir(saveName).listFiles { f -> f.name.matches(Regex("slot\\d+\\.state")) }.orEmpty()
            .mapNotNull { f ->
                val slot = f.name.removePrefix("slot").removeSuffix(".state").toIntOrNull() ?: return@mapNotNull null
                SaveSlot(slot, f, thumbFile(saveName, slot).takeIf { it.exists() }, f.lastModified())
            }
            .sortedBy { it.slot }
    }

    /** The auto-save's thumbnail, if both it and its state exist. Call off the main thread. */
    fun autoThumbnail(saveName: String): File? =
        thumbFile(saveName, SaveSlot.AUTO_SLOT).takeIf { it.exists() && stateFile(saveName, SaveSlot.AUTO_SLOT).exists() }

    suspend fun hasAutoSave(saveName: String): Boolean = withContext(Dispatchers.IO) { stateFile(saveName, SaveSlot.AUTO_SLOT).exists() }

    /** The slot "Save to a new slot" should use. */
    suspend fun nextFreeSlot(saveName: String): Int = (slots(saveName).filter { !it.isAuto }.maxOfOrNull { it.slot } ?: 0) + 1

    /** Saves the running game into [slot] with a thumbnail. Returns an error message or null. */
    suspend fun save(saveName: String, slot: Int): String? = withContext(Dispatchers.IO) {
        dir(saveName).mkdirs()
        NativeBridge.nativeSaveState(stateFile(saveName, slot).absolutePath)?.let { return@withContext it }
        captureFrame()?.let { bmp ->
            runCatching { thumbFile(saveName, slot).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            bmp.recycle()
        }
        null
    }

    /** Loads [slot] into the running game. Returns an error message or null. */
    suspend fun load(saveName: String, slot: Int): String? = withContext(Dispatchers.IO) {
        val file = stateFile(saveName, slot)
        if (!file.exists()) "That save state is gone" else NativeBridge.nativeLoadState(file.absolutePath)
    }

    suspend fun delete(saveName: String, slot: Int) = withContext(Dispatchers.IO) {
        stateFile(saveName, slot).delete()
        thumbFile(saveName, slot).delete()
        Unit
    }

    companion object {
        /** The last emulated picture as a Bitmap (native resolution), or null before the first frame. */
        fun captureFrame(): Bitmap? {
            val data = NativeBridge.nativeCaptureFrame() ?: return null
            val w = data[0]
            val h = data[1]
            if (w <= 0 || h <= 0 || data.size < 2 + w * h) return null
            return Bitmap.createBitmap(data, 2, w, w, h, Bitmap.Config.ARGB_8888)
        }
    }
}
