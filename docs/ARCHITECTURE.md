# 16-Bit Den — architecture & build plan

Working name **16-Bit Den** (sibling of Cartridge Den and DS Den). Application ID
`com.quillandcell.bitden` (no Nintendo trademark in the name or ID).

## 1. Modules

```
SNES Emulator/
├─ core-bsnes/            GPLv3 emulator core ONLY → libbsnes_libretro.so (no app code)
│   └─ src/main/cpp/CMakeLists.txt   builds third_party/bsnes (same file list as upstream's Android.mk)
├─ third_party/bsnes/     vendored libretro/bsnes @ 63ee22f, + patches/0001-0003
├─ third_party/oboe/      Oboe 1.10.0 source (Apache 2.0), built with add_subdirectory (no Prefab)
├─ app/                   the app (Kotlin + Compose) and its own native frontend
│   ├─ src/main/cpp/frontend/   portable C++ libretro frontend (host-tested)
│   ├─ src/main/cpp/android/    Oboe audio, GLES 3 renderer, JNI bridge → libdenfrontend.so
│   └─ src/main/java/...        MVVM: emu/, rom/, data/db/, ui/
├─ native-tests/          desktop CMake project: core + frontend + homebrew ROM tests
└─ tools/testrom/         generator for "Den Test Pattern", our CC0 homebrew test ROM
```

The app never links against the core. `libdenfrontend.so` `dlopen()`s `libbsnes_libretro.so`
and uses only the public libretro C API (`CoreApi` in `core_api.h`). The core can be updated or
swapped without touching app code, and the GPL core stays cleanly in its own module.

> GPL note: running the core in the same process makes the whole app a "combined work", so the
> entire app is distributed under GPLv3 with public source (same as DS Den). Selling it on
> Google Play is allowed; the in-app licenses screen links to the source.

## 2. Native bridge (JNI ⇄ libretro)

```
 Kotlin (main thread)          libdenfrontend.so                          libbsnes_libretro.so
 ─────────────────────         ──────────────────────────────────────     ──────────────────────
 EmulatorSession ──JNI──▶ jni_bridge.cpp ──▶ EmuLoop (1 thread) ──calls──▶ retro_run() …
   launch/pause/stop              │            │  tasks queue (reset,             │
   setButtons ──────────▶ LibretroHost.buttons (atomic) ◀── input_state ────────┤
                                  │            │                                  │
 GLSurfaceView (GL thread)        │   FrameBuffer (triple buffer, RGB565) ◀── video_refresh
   onDrawFrame ──JNI──▶ GlRenderer.draw() ◀───┘                                  │
                                  │                                               │
 Oboe callback (audio RT thread)  AudioRing (lock-free SPSC, int16 stereo) ◀── audio_sample_batch
   AudioOutput.onAudioReady ◀─────┘
```

* **One emulation thread** (`EmuLoop`). Everything that touches the core from elsewhere
  (load, reset, SRAM flush, save states, cheats) is posted to it and runs between frames.
* **Pacing is audio-driven**: run frames until the ring holds ~64 ms of sound, then sleep for the
  time the extra sound takes to play (1–2 wake-ups per frame). That locks speed to the real SNES
  (60.0988 / 50.007 fps) with no audio gaps. Falls back to a timer when there's no audio, when the
  stream died (live `active()` check every frame), or when the output stops reading for 3 frames;
  switches back as soon as it reads again. Fast-forward runs N frames per tick and mutes audio.
* **Video**: core's 0RGB1555 → RGB565 into a triple buffer; GL thread uploads the newest frame
  once per vsync. Neither side ever blocks the other.
* **Audio**: Oboe, low-latency + exclusive, stream opened at the core rate (48 kHz) with Oboe's
  resampler; reopens automatically when headphones/Bluetooth change.
* **Saves**: bsnes writes `<game>.srm` into `files/saves`. A 7-line patch adds
  `retro_bsnes_flush_sram()` so the app also writes it on every pause/background.
* **Chips**: `bsnes_coprocessor_prefer_hle=ON` → DSP-1/2/3/4, CX4, ST010 run without firmware
  dumps; Super FX and SA-1 are emulated natively by bsnes.

## Rewind, fast-forward, shaders (Phase 3)

* **Rewind** (`frontend/rewind_buffer.*`, `EmuLoop`): a snapshot every 2nd frame (30 Hz) is
  stored as LZ4(XOR with the previous snapshot) in a 32 MB budget; oldest dropped first.
  Holding rewind steps back one snapshot per display frame (2x speed backwards), muted.
  Host-measured cost ~0.2–0.3 ms per snapshot; the on-device test checks it stays < 4 ms.
* **Save guard** ("rewind never eats your save"): rewinding also reverts battery RAM. Before a
  rewind the newest save is flushed to disk; afterwards, if battery RAM was reverted and the game
  hasn't written to it since, flushes are skipped and the .srm that bsnes writes on unload is put
  back. As soon as the game saves again, that save is written normally. Uses bsnes patch 0002.
* **Fast-forward**: 1x / 2x / 4x (toolbar chip, or hold R2), sound muted while fast.
* **Shaders** (`gl_renderer.cpp`): Pixel-perfect, Sharp Bilinear (default), Subtle CRT
  scanlines, LCD grid. All compiled on the GL thread at surface creation; selection is an atomic;
  fragment math is `highp`. `ShaderCompileTest` compiles and draws all four on the device GPU.

## Controls, Quick Menu, settings (Phase 4)

* **Touch** (`input/TouchResolver.kt`, pure Kotlin + JVM tests): one full-screen surface owns
  every finger. A finger belongs to the control it landed on until lifted, so thumbs slide
  around the 8-way D-pad (diagonal assist widens diagonals to 60°) and across the face diamond,
  whose overlap zones press neighbours together (B→Y+B roll). Haptic tick on each new press.
* **Layouts** (`input/TouchLayout.kt`): positions as screen fractions, separate portrait and
  landscape layouts, size + visibility sliders, reset; editor = drag controls.
* **Controllers** (`input/ControllerManager.kt`, `GamepadInput.kt`): per-controller mappings
  (keyed by InputDevice.descriptor), "press a button" remapping, analog triggers as L2/R2.
  Defaults: L2 hold = rewind, R2 hold = fast-forward, Home = Quick Menu; L3+R3 or
  Select+Start (1 s) also open it. Touch controls hide while a controller is connected.
* **Immersive HUD**: no toolbar; corner ☰ / Back / controller hotkey opens the Quick Menu
  (game pauses while it's open). Pause reasons: user, background, audio focus, menu.
* **Settings** (`settings/`): global defaults in SharedPreferences, per-game overrides in
  `game_settings` (aspect, integer scale, shader, crop overscan, run-ahead, touch layout).
  Schema v2 adds `crop_overscan`, `run_ahead` via an AutoMigration (MigrationTest checks it).
* **Pro features** (`settings/Entitlements.kt`): rewind, fast-forward, CRT/LCD shaders,
  unlimited save states, cheats, save export. Sold by Play Billing in the freemium flavor (Phase 6).
* **Audio focus**: calls / other media pause the game (transient losses resume by themselves).

## Save states, covers, cheats, .srm (Phase 5)

* **Save states** (`saves/SaveStateStore.kt`, native `state_file.cpp`): files/states/<saveName>/
  slot<N>.state (+ .png thumbnail). Header "DEN1" + size; written to .tmp then renamed. Found by
  file and keyed by the save name (like .srm), so they survive removing/re-adding folders — the
  `save_states` table stays unused on purpose. Loading a state goes through the rewind save guard:
  it never overwrites a newer battery save on disk. A state from another core version (different
  size) is refused with a clear message.
* **Slot 0 = auto-save**, written when the game is quit or the app goes to the background
  (setting, on by default). **Auto-resume** (off by default) starts from it; the library's details
  sheet offers Continue / Start fresh, and an in-game notice offers "Start fresh" after a resume.
* **Covers**: "Use this picture as the game's cover" saves the last frame to files/covers and sets
  `games.cover_path` (new file name each time, old one deleted). See "Library views and cover art (1.1.0)" for the rest.
* **Cheats** (`cheats/CheatCodes.kt` + JVM tests): Game Genie, Pro Action Replay (with or without
  colon) and raw codes, several per cheat. Normalised to lowercase single codes for bsnes, applied
  at launch and immediately on every change.
* **Battery saves**: export / import one .srm (system file picker; the old one kept as .srm.bak;
  refused while that game is running) and "Back up all battery saves" as one .zip.
* Free: 1 manual slot + auto-save. Pro: unlimited slots, cheats, .srm export/import/backup.

## 3. Room schema (v2)

| Table | Key columns | Purpose |
|---|---|---|
| `rom_folders` | id, tree_uri (unique), display_name, last_scan_at | SAF folders the user granted |
| `games` | id, folder_id → rom_folders (cascade), document_uri (unique), display_title, header_title, region, map_mode, chip, rom/sram size, **crc32**, last_played_at, play_time_seconds, is_favorite, cover_path | the library |
| `save_states` | id, game_id → games (cascade), slot (unique per game; 0 = auto), file_path, thumbnail_path, core_version | thumbnail save states |
| `cheats` | id, game_id → games (cascade), description, code, format (GAME_GENIE / PRO_ACTION_REPLAY / RAW), enabled, sort_order | cheat manager |
| `game_settings` | game_id (PK, cascade), aspect_mode, integer_scale, shader, controller_layout | per-game overrides |

`games.save_name` (Phase 2) is the game's battery-save name, chosen once and never changed:
the user's file name ("Chrono Trigger (USA)") so saves match RetroArch/PC emulators, plus a CRC
tag ("Game [1A2B3C4D]") only if a *different* game already uses that name. The ROM runs from
the single active copy `cache/run/<save_name>.sfc` (folder emptied before each launch and at
app start), so bsnes writes `files/saves/<save_name>.srm`.

Exported JSON schema: `app/schemas/` (created on first build; commit it). Still version 1:
nothing has shipped yet, so the schema was edited in place.

## 1.0 polish (rc2)

* **Input**: two players (`input/Players.kt`: first controller = player 1, second = player 2,
  swappable in the Quick Menu; touch is always player 1). Turbo is done natively per frame
  (`LibretroHost::applyTurbo`: 2 frames on / 2 off). Touch L / R toggle mode lives in
  `TouchResolver`. Controller hotkeys QUICK_SAVE / QUICK_LOAD (R3 / L3 held ½ s, slot 1).
  In the library a controller's A = select and B = back.
* **Backup**: `res/xml/backup_rules.xml` + `data_extraction_rules.xml` keep cloud backups to
  battery saves and settings (under Android's 25 MB cap); states and covers go only in
  device-to-device transfer. The library DB is never restored (its folder grants don't survive).
* **Release hygiene**: no info/debug native logs or core chatter in release (`NDEBUG`), debug
  Free/Pro override ignored in release, native symbol tables in the AAB, all pickers and links
  guarded against missing apps (`ui/SafeLaunch.kt`).

## 1.0 features (rc3)

* **Patches** (`rom/RomPatcher.kt`, pure + unit-tested): IPS, BPS, UPS applied in memory at
  launch; BPS/UPS source CRC checked with and without a copier header. One patch per game in
  `files/patches/<gameId>/`; a patched game plays under the save name `<saveName>~<patch>`.
* **Save-sync folder** (`saves/SaveSync.kt`): SAF tree; pull newer `.srm` before load, push after
  unload and on going to the background; "Sync now" = newest wins; replaced saves kept as
  `.srm.bak`; equal time stamps after each copy so nothing ping-pongs.
* **Ports** (`input/Players.kt` `PortDevices`, per game in settings keyed by save name): port 1
  controller / mouse, port 2 controller / multitap / Super Scope / mouse. Multitap = players
  2-5 as libretro ports 1-4 (host `kMaxPorts = 5`). Super Scope uses the core's touchscreen
  light-gun mode (`bsnes_touchscreen_lightgun`): the host answers RETRO_DEVICE_POINTER with the
  aim point, and the extra buttons as "finger counts". Mouse deltas add up in the host and are
  consumed on read. `ui/emulator/TouchAim.kt` maps touches on the picture via the renderer's
  last viewport (`nativeViewport`).
* **Touch themes** (`ui/emulator/TouchTheme.kt`): Lavender, Midnight, Sunset, Outline.
* **Archives & formats** (rc4): `.zip` and `.7z` (Apache Commons Compress + XZ for Java; the
  archive is read into memory, max 64 MB, decoder memory capped at 192 MB) plus `.fig` / `.swc`
  copier dumps. `cheats/CheatFiles.kt` imports RetroArch, Snes9x/bsnes text and old Snes9x
  binary `.cht` files.

## 1.0 review fixes (rc5, from competitors' 1-3 star reviews)

* **Picture size & position** (`frontend/picture_rect.h`, pure + host-tested; `PicturePlacement`
  in settings, one per orientation): size 50-100 %, position top → bottom of the free space. The
  GL view now fills the screen in both orientations; the renderer places the picture inside it.
  Portrait default = top (same as before), landscape = centred.
* **Stretch to fill** (`AspectMode.STRETCH` = 2): whole screen in landscape, full width at 4:3 in
  portrait; integer scaling ignored.
* **Sound** (`frontend/audio_gain.h`): game volume (squared curve, applied in the Oboe callback)
  and "Bluetooth headphones": 8 Oboe bursts instead of 2 and a 128 ms pacing target instead of 64.
* **Saves**: the host writes the `.srm` within ~5 s of the game changing battery RAM
  (`LibretroHost::autoFlushSram`, every 300 frames, only when changed, skipped mid-rewind, save
  guard respected). Core patch 0003 writes saves via `.tmp` + rename, and keeps S-RTC / SPC7110
  clocks in `<game>.rtc` (upstream dropped them).
* **First run**: `ui/WelcomeCards.kt` (games folder, Quick Menu, saves); reopen from ⚙ → How it works.

## Home screen (rc6)

* `ui/home/HomeScreen.kt` is the start screen (`Screen.HOME`): header with greeting and a ⚙ menu
  (folders, rescan, single file, backup, how it works, licenses); a Continue playing card for the
  game played last, showing the auto-save thumbnail (`SaveStateStore.autoThumbnail`), else the
  player's cover, else the gradient, with Resume (from the auto-save) or Play; four tiles (My
  library, Add games, ROM hacks = choose game then patch file, Save sync); Recently played row.
* The library is one level down (back arrow / Back → home). Folders and licenses return to
  whichever screen opened them. Dark theme now sets the `surfaceContainer*` roles to plum.

## Billing & flavors (Phase 6)

* **Two product flavors** (dimension `store`):
  * `freemium` — Free + one-time **Pro** in-app product `pro_unlock` ($4.99) via Play Billing 9.1.
    Only this flavor links `com.android.billingclient`.
  * `paid` — paid-upfront edition: everything unlocked, **no billing SDK at all**
    (`BuildConfig.PAID_UPFRONT = true`).
* **`billing/ProStore`** (main) is the interface; each flavor supplies `ProStoreFactory`.
  `PlayBillingStore` connects with auto-reconnect, loads the product price, calls
  `queryPurchasesAsync` on launch and on every `onResume`, acknowledges new purchases, and
  treats PENDING purchases as not-yet-Pro. The last confirmed state is cached, so Pro works offline.
* **`Entitlements`** is the only thing the rest of the app asks ("is rewind allowed?").
  When it changes mid-game, `EmulatorSession.onEntitlementsChanged()` refreshes the Running state.
* **UI**: `ui/pro/ProUpgradeSheet` (what's included, price, Restore purchases). Every locked
  feature opens it: CRT/LCD shaders, rewind/FF and cheats in the Quick Menu, extra save slots,
  .srm export/backup in the library. Debug builds add a library ⋮ item that cycles
  real → pretend Free → pretend Pro.
* **R8**: `proguard-rules.pro` keeps `NativeBridge` and every `native` method (JNI looks them up
  by name). Room and Play Billing ship their own consumer rules inside their AARs.

## 4. Phased build plan

| Phase | Scope | Done when |
|---|---|---|
| **1 — Core boots** ✅ | core-bsnes module, libretro host, EmuLoop, Oboe, GLES renderer (8:7/4:3 + integer scale), JNI, ROM header parser, Room schema, homebrew test ROM, host + JVM + instrumented tests, licenses screen, icon | test pattern shows picture + beep on a phone; all tests pass |
| **2 — Library** ✅ | SAF folder picker (OpenDocumentTree, persisted), background scanner (.sfc/.smc/.zip, header + CRC), Compose library grid (recent, favorites, search), game details, auto-resume | point at a folder, tap a game, play |
| **3 — Rewind, FF, shaders** ✅ | rewind ring buffer (XOR-delta + LZ4 snapshots every frame, 10–15 s, hold-to-scrub), 2×/4× fast-forward, Sharp Bilinear / CRT scanlines / LCD grid shaders | hold rewind recovers a missed jump smoothly |
| **4 — Controls** ✅ | real SNES touch overlay (diagonal assist, haptics, opacity, layout editor), controller auto-detect + remapping, hotkeys | comfortable on phone, tablet, foldable and with a Bluetooth pad |
| **5 — Saves & cheats** ✅ | thumbnail save-state slots, .srm export/import (SAF), Game Genie / PAR manager | saves move to/from PC emulators |
| **6 — Billing & polish** ✅ | Play Billing 9 Pro unlock (`freemium`) + paid-upfront flavor (`paid`), Pro sheet, restore, debug toggle, R8 rules, store listing, release AAB | ready for Play review |

## Den family cross-links (rc7)

* `family/DenFamily.kt` is identical in every Den app (only its package line differs): the five
  apps, what each plays (file extensions), badge text and colour, and a `listed` switch per app.
  Release builds show only listed apps; debug builds show all so the UI can be tested.
  `family/ThisDen.kt` says which member this app is. No brand names (trademark rules).
* Home: a "Found N games for <sister app>" card when a complete scan saw files only a sister app
  plays (counted by extension in `LibraryScanner`, never opened; persisted in GlobalSettings;
  "Not now" hides it for good), a "More from the Den family" row, and ⚙ → More Dens.
* Buttons open the sister app if installed, else its Play page (`market://`, web fallback), with
  `referrer=utm_source=<app>&utm_medium=den_family` so Play Console shows where installs came from.
  `<queries>` lists just the four sister packages (Open vs Get). Opening Play uses the Play Store app (no network code of our own).
* When an app goes live: set its `listed = true` in DenFamily.kt and ship that file to the others.

## Shared "More from the Den" section (rc8)

* `den/DenFamily.kt` is the family's shared, View-based file, copied from Cartridge Den with only
  the package line changed (keep it identical across apps). Its icons are the ten
  `res/drawable/den_icon_<key>_{bg,fg}.xml` copies, kept from shrinking by `res/raw/keep.xml`.
* `den/DenFamilyCompose.kt` is 16-Bit Den's glue: `DenHomeSection` (last item on Home, 18 dp top
  margin), `DenMoreDialog` (⚙ → More from the Den: `settingsRows`, since there's no settings page),
  `DenAppIcon`, and the `DenFamily.Style` from the theme (surfaceContainerHigh, onSurface,
  onSurfaceVariant, primary, onPrimary). Rebuilt on every resume so Open / Get it stay current.
* Still 16-Bit Den's own: `family/` (extension → sister app for the scanner and the "Found N games"
  card, which now shows the sister app's real icon).


## Library views and cover art (1.1.0)
* **Views**: grid (cover tiles) or list (small cover, title, "16-bit · SFC · USA", last played); toolbar toggle,
  remembered in GlobalSettings.libraryView. Sort chip: A–Z, recently played, most played (play time), recently
  added (LibrarySort, remembered). Search box filters title, file name and header title.
* **Covers** (`covers/CoverRepository`), in order: (a) embedded art: SNES cartridge files have none;
  (d) USER: "Set cover…" (system photo picker) / in-game picture → files/covers, `games.cover_path`, wins over
  everything; (b) LOCAL: same-named .png/.jpg/.jpeg/.webp beside the game, in its "covers" subfolder, or any
  "covers" folder in the tree (`LocalCoverMatcher`, found during the scan), copied shrunk to
  files/cover-cache/local/<gameId>.jpg; (c) ONLINE: libretro-thumbnails Named_Boxarts, name from the bundled
  CRC32 → No-Intro list (assets/covers/snes_nointro.gzdata, CC BY-SA 4.0) or a cleaned file-name match against
  it, cached as files/cover-cache/online/<CRC>.jpg (misses as <CRC>.none until "Refresh covers"); (e) placeholder
  tile in the Den plum/lavender/cream colors. No schema change (DB stays v2).
* **Network**: `covers/CoverDownloader` is the only network code (NetworkUseTest enforces it). HTTPS GET to
  raw.githubusercontent.com only, no redirects, no cookies/IDs. Automatic passes only on unmetered networks;
  "Refresh covers" on any. Asked once at first launch (default Yes); Library/Home ⋮ → Cover art has the switch,
  Refresh covers and Clear cover cache. cover-cache/ is excluded from cloud backup.
