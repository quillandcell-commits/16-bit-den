package com.quillandcell.bitden

import android.app.Application
import com.quillandcell.bitden.billing.ProStore
import com.quillandcell.bitden.billing.ProStoreFactory
import com.quillandcell.bitden.covers.CoverRepository
import com.quillandcell.bitden.data.db.DenDatabase
import com.quillandcell.bitden.data.library.LibraryRepository
import com.quillandcell.bitden.emu.EmulatorSession
import com.quillandcell.bitden.input.ControllerManager
import com.quillandcell.bitden.data.db.GameEntity
import com.quillandcell.bitden.rom.PatchStore
import com.quillandcell.bitden.rom.RomPatcher
import com.quillandcell.bitden.rom.RomImporter
import com.quillandcell.bitden.saves.SaveFiles
import com.quillandcell.bitden.saves.SaveSync
import com.quillandcell.bitden.saves.SaveStateStore
import com.quillandcell.bitden.settings.Entitlements
import com.quillandcell.bitden.settings.GlobalSettings
import com.quillandcell.bitden.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Tiny manual dependency container: no DI framework needed at this size. */
class DenApplication : Application() {
    /** Lives as long as the process: library scans and saves must not die with a screen. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: DenDatabase by lazy { DenDatabase.create(this) }
    /** Cover art: the player's own, same-named local images, optional libretro-thumbnails box art. */
    val covers: CoverRepository by lazy { CoverRepository(this, globalSettings, database.games(), appScope) }
    val library: LibraryRepository by lazy { LibraryRepository(this, database, appScope, covers) }
    val romImporter: RomImporter by lazy { RomImporter(this) }
    val patches: PatchStore by lazy { PatchStore(this) }

    /** The save name a library game plays under: its own, or a separate one while it's patched. */
    fun saveNameFor(game: GameEntity): String =
        RomPatcher.patchedSaveName(game.saveName, patches.active(game.id)?.name)
    val globalSettings: GlobalSettings by lazy { GlobalSettings(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(globalSettings, database.gameSettings()) }
    /** Free vs Pro. The paid edition is always Pro; the freemium one asks Google Play. */
    val entitlements: Entitlements by lazy { Entitlements(this, BuildConfig.PAID_UPFRONT, allowDebugOverride = BuildConfig.DEBUG) }
    val proStore: ProStore by lazy { ProStoreFactory.create(this, entitlements) }
    val controllers: ControllerManager by lazy { ControllerManager(this, globalSettings) }
    val saveStates: SaveStateStore by lazy { SaveStateStore(this) }
    val saveFiles: SaveFiles by lazy { SaveFiles(this, database.games()) }
    val saveSync: SaveSync by lazy { SaveSync(this, globalSettings) { saveFiles.saveDir } }
    val session: EmulatorSession by lazy {
        EmulatorSession(this, settings, entitlements, saveStates, saveFiles, database.cheats(), saveSync) { gameId, seconds ->
            library.addPlayTime(gameId, seconds)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // No game can be running in a fresh process: drop any leftover temporary ROM copy
        // (off the main thread; RomImporter serialises it with a launch's own copy).
        appScope.launch(Dispatchers.IO) { romImporter.clearRunDir() }
        // Pick up games added, renamed or deleted while the app was closed (fast: unchanged
        // files aren't re-read).
        library.rescanAll()
        // Restore a Pro purchase (or notice a refund) and follow changes in a running game.
        proStore.start()
        appScope.launch { entitlements.isPro.drop(1).collect { session.onEntitlementsChanged() } }
    }
}
