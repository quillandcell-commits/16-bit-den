package com.quillandcell.bitden.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A folder plus how many games it holds (for the Folders screen). */
data class FolderWithCount(
    @Embedded val folder: RomFolderEntity,
    @ColumnInfo(name = "game_count") val gameCount: Int,
)

@Dao
interface RomFolderDao {
    @Query("SELECT * FROM rom_folders ORDER BY display_name COLLATE NOCASE")
    fun observeAll(): Flow<List<RomFolderEntity>>

    @Query(
        """SELECT rom_folders.*, (SELECT COUNT(*) FROM games WHERE games.folder_id = rom_folders.id) AS game_count
           FROM rom_folders ORDER BY display_name COLLATE NOCASE"""
    )
    fun observeWithCounts(): Flow<List<FolderWithCount>>

    @Query("SELECT * FROM rom_folders")
    suspend fun all(): List<RomFolderEntity>

    @Query("SELECT * FROM rom_folders WHERE tree_uri = :treeUri")
    suspend fun findByTreeUri(treeUri: String): RomFolderEntity?

    // Blocking (scanner thread)
    @Query("UPDATE rom_folders SET last_scan_at = :time WHERE id = :id")
    fun markScannedBlocking(id: Long, time: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(folder: RomFolderEntity): Long

    @Query("UPDATE rom_folders SET last_scan_at = :time WHERE id = :id")
    suspend fun markScanned(id: Long, time: Long)

    @Delete
    suspend fun delete(folder: RomFolderEntity)
}

@Dao
interface GameDao {
    @Query("SELECT * FROM games ORDER BY display_title COLLATE NOCASE")
    fun observeAll(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE last_played_at IS NOT NULL ORDER BY last_played_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 10): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE is_favorite = 1 ORDER BY display_title COLLATE NOCASE")
    fun observeFavorites(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun get(id: Long): GameEntity?

    @Query("SELECT * FROM games")
    suspend fun all(): List<GameEntity>

    @Query("SELECT * FROM games WHERE document_uri = :uri")
    suspend fun findByUri(uri: String): GameEntity?

    @Query("SELECT * FROM games WHERE folder_id = :folderId")
    suspend fun inFolder(folderId: Long): List<GameEntity>

    // ---- Blocking versions for LibraryScanner (always called on a background thread) ----
    @Query("SELECT * FROM games WHERE folder_id = :folderId")
    fun inFolderBlocking(folderId: Long): List<GameEntity>

    @Query("SELECT crc32 FROM games WHERE save_name = :saveName LIMIT 1")
    fun crcOwningSaveNameBlocking(saveName: String): Long?

    @Query("SELECT * FROM games WHERE folder_id IS NULL AND crc32 = :crc32 LIMIT 1")
    fun singleFileWithCrcBlocking(crc32: Long): GameEntity?

    @Upsert
    fun upsertBlocking(game: GameEntity): Long

    @Query("DELETE FROM games WHERE id IN (:ids)")
    fun deleteAllBlocking(ids: List<Long>)

    @Upsert
    suspend fun upsert(game: GameEntity): Long

    @Query("UPDATE games SET cover_path = :path WHERE id = :id")
    suspend fun setCover(id: Long, path: String?)

    @Query("UPDATE games SET is_favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE games SET last_played_at = :time, play_time_seconds = play_time_seconds + :addedSeconds WHERE id = :id")
    suspend fun recordPlay(id: Long, time: Long, addedSeconds: Long)

    @Query("DELETE FROM games WHERE id IN (:ids)")
    suspend fun deleteAll(ids: List<Long>)
}

@Dao
interface SaveStateDao {
    @Query("SELECT * FROM save_states WHERE game_id = :gameId ORDER BY slot")
    fun observeForGame(gameId: Long): Flow<List<SaveStateEntity>>

    @Upsert
    suspend fun upsert(state: SaveStateEntity): Long

    @Query("DELETE FROM save_states WHERE game_id = :gameId AND slot = :slot")
    suspend fun delete(gameId: Long, slot: Int)
}

@Dao
interface CheatDao {
    @Query("SELECT * FROM cheats WHERE game_id = :gameId ORDER BY sort_order, id")
    fun observeForGame(gameId: Long): Flow<List<CheatEntity>>

    @Query("SELECT * FROM cheats WHERE game_id = :gameId AND enabled = 1 ORDER BY sort_order, id")
    suspend fun enabledForGame(gameId: Long): List<CheatEntity>

    @Upsert
    suspend fun upsert(cheat: CheatEntity): Long

    @Delete
    suspend fun delete(cheat: CheatEntity)
}

@Dao
interface GameSettingsDao {
    @Query("SELECT * FROM game_settings WHERE game_id = :gameId")
    suspend fun get(gameId: Long): GameSettingsEntity?

    @Upsert
    suspend fun upsert(settings: GameSettingsEntity)

    @Query("DELETE FROM game_settings WHERE game_id = :gameId")
    suspend fun delete(gameId: Long)

    /** Every game's own settings (for the "N settings just for this game" notes). */
    @Query("SELECT * FROM game_settings")
    fun observeAll(): Flow<List<GameSettingsEntity>>
}
