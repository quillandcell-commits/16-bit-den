package com.quillandcell.bitden.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RomFolderEntity::class,
        GameEntity::class,
        SaveStateEntity::class,
        CheatEntity::class,
        GameSettingsEntity::class,
    ],
    version = 3,
    exportSchema = true, // JSON schemas in app/schemas/: keep every version, migrations are checked against them
    autoMigrations = [
        // v2: game_settings.crop_overscan + run_ahead (new nullable columns, no data changes)
        AutoMigration(from = 1, to = 2),
        // v3: game_settings ff_speed, auto_resume, touch_theme, picture_portrait, picture_landscape (nullable, no data changes)
        AutoMigration(from = 2, to = 3),
    ],
)
abstract class DenDatabase : RoomDatabase() {
    abstract fun romFolders(): RomFolderDao
    abstract fun games(): GameDao
    abstract fun saveStates(): SaveStateDao
    abstract fun cheats(): CheatDao
    abstract fun gameSettings(): GameSettingsDao

    companion object {
        fun create(context: Context): DenDatabase =
            Room.databaseBuilder(context.applicationContext, DenDatabase::class.java, "den.db").build()
    }
}
