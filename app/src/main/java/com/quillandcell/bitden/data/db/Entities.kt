package com.quillandcell.bitden.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room schema v1 for the game library. Designed up-front for the whole MVP so later phases add
 * features without schema migrations. (Phase 1 only uses it in tests.)
 *
 *  rom_folders 1 ──< games 1 ──< save_states
 *                         1 ──< cheats
 *                         1 ──1 game_settings
 *
 * Only metadata lives here. ROMs stay where the user keeps them (SAF), saves live in
 * files/saves (.srm) and files/states (save-state blobs + thumbnails).
 */

/** A folder the user granted with the system folder picker (persisted SAF tree permission). */
@Entity(tableName = "rom_folders", indices = [Index(value = ["tree_uri"], unique = true)])
data class RomFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "tree_uri") val treeUri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_scan_at") val lastScanAt: Long? = null,
)

/** One game file found by the scanner (or opened directly). */
@Entity(
    tableName = "games",
    foreignKeys = [ForeignKey(
        entity = RomFolderEntity::class, parentColumns = ["id"], childColumns = ["folder_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index(value = ["document_uri"], unique = true),
        Index("folder_id"), Index("crc32"), Index("last_played_at"), Index("is_favorite"), Index("save_name"),
    ],
)
data class GameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "folder_id") val folderId: Long?,
    @ColumnInfo(name = "document_uri") val documentUri: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    /** Shown in the library: cleaned-up file name (users name their own files best). */
    @ColumnInfo(name = "display_title") val displayTitle: String,
    /** Internal cartridge title from the ROM header. */
    @ColumnInfo(name = "header_title") val headerTitle: String?,
    val region: String?,
    @ColumnInfo(name = "map_mode") val mapMode: String?,
    val chip: String?,
    @ColumnInfo(name = "rom_size_bytes") val romSizeBytes: Int,
    @ColumnInfo(name = "sram_size_bytes") val sramSizeBytes: Int,
    /** CRC32 of the ROM data (no copier header): identifies the game even if the file moves. */
    val crc32: Long,
    /**
     * Name of the battery save, files/saves/<save_name>.srm. Chosen once (see SaveNames) and
     * never changed, so renaming or moving the ROM keeps its save.
     */
    @ColumnInfo(name = "save_name") val saveName: String,
    @ColumnInfo(name = "file_size") val fileSize: Long,
    @ColumnInfo(name = "file_last_modified") val fileLastModified: Long,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_played_at") val lastPlayedAt: Long? = null,
    @ColumnInfo(name = "play_time_seconds") val playTimeSeconds: Long = 0,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    /**
     * The player's own cover: an in-game picture or a photo/file chosen with "Set cover…".
     * Downloaded box art and same-named local images live in files/cover-cache (CoverRepository).
     */
    @ColumnInfo(name = "cover_path") val coverPath: String? = null,
)

/** Slot 0 = automatic "resume" state; 1..n = manual slots (free tier: 1 manual slot). */
@Entity(
    tableName = "save_states",
    foreignKeys = [ForeignKey(
        entity = GameEntity::class, parentColumns = ["id"], childColumns = ["game_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index(value = ["game_id", "slot"], unique = true)],
)
data class SaveStateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    val slot: Int,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "thumbnail_path") val thumbnailPath: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    /** bsnes states only load in the same core version: stored so we can warn the user. */
    @ColumnInfo(name = "core_version") val coreVersion: String,
)

enum class CheatFormat { GAME_GENIE, PRO_ACTION_REPLAY, RAW }

@Entity(
    tableName = "cheats",
    foreignKeys = [ForeignKey(
        entity = GameEntity::class, parentColumns = ["id"], childColumns = ["game_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("game_id")],
)
data class CheatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    val description: String,
    /** One or more codes separated by '+', exactly as the user typed them. */
    val code: String,
    val format: CheatFormat,
    val enabled: Boolean = true,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
)

/** Per-game overrides of the global settings; null = use the global default. */
@Entity(
    tableName = "game_settings",
    foreignKeys = [ForeignKey(
        entity = GameEntity::class, parentColumns = ["id"], childColumns = ["game_id"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class GameSettingsEntity(
    @PrimaryKey @ColumnInfo(name = "game_id") val gameId: Long,
    @ColumnInfo(name = "aspect_mode") val aspectMode: String? = null,
    @ColumnInfo(name = "integer_scale") val integerScale: Boolean? = null,
    val shader: String? = null,
    /** Touch layout for this game (LayoutPair.encode(): portrait + landscape). */
    @ColumnInfo(name = "controller_layout") val controllerLayout: String? = null,
    // Added in schema v2:
    /** Hide the 8-line borders above and below 224-line pictures (bsnes "show overscan" off). */
    @ColumnInfo(name = "crop_overscan") val cropOverscan: Boolean? = null,
    /** 1 frame of run-ahead (lower input lag, ~2x CPU). */
    @ColumnInfo(name = "run_ahead") val runAhead: Boolean? = null,
    // Added in schema v3 ("Game settings": one setting at a time):
    /** Fast-forward speed, 2 or 4. */
    @ColumnInfo(name = "ff_speed") val fastForwardSpeed: Int? = null,
    /** Start from the auto-save instead of power-on. */
    @ColumnInfo(name = "auto_resume") val autoResume: Boolean? = null,
    /** Touch control style (TouchTheme name). */
    @ColumnInfo(name = "touch_theme") val touchTheme: String? = null,
    /** Picture size and position when held upright / sideways (PicturePlacement.encode()). */
    @ColumnInfo(name = "picture_portrait") val picturePortrait: String? = null,
    @ColumnInfo(name = "picture_landscape") val pictureLandscape: String? = null,
)
