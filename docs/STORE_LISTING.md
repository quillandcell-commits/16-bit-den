# 16-Bit Den — Play Store listing & release checklist

Draft for review. Publisher: Quill and Cell LLC. Package: `com.quillandcell.bitden`.

## Listing text

**App name (30):** `16-Bit Den Retro Game Emulator` (exactly 30; no console names in the title)

**Short description (80):**
`Accurate 16-bit retro emulator with rewind, save states, cheats and ROM hacks.`

> Rule: no "no ads", "free", "sale", price or "limited time" wording in the title or short description
> (Play flags it as promotional). "No ads" is fine in the full description.
>
> Translations: the listing also exists in 13 languages (es-419, es-US, es-ES, pt-BR, fr, de, it, ja, ko, id, tr, pl),
> filled via Play Console > Store listing > Import a file. Any change to the English listing must be
> re-translated and re-imported for all 13.

**Full description:** (v1.1.0; plain text also in `store/listing_en-US.txt`, translations in `store/bitden_translations.txt`)

> 16-Bit Den is a retro game emulator that plays the SNES game files you own with near-perfect accuracy, powered by the open-source bsnes engine.
>
> Accurate. Built on bsnes, one of the most accurate engines available, including enhancement chips such as Super FX, SA-1, DSP and Cx4.
>
> A library that looks the part. Browse your games as a grid of covers or a compact list, search by name, and sort A–Z, by recently played, most played or recently added. Covers come from a picture you choose, a same-named image next to the game file, or the optional cover art download. Games without one get a tidy title tile.
>
> Comfortable. A full-size touch pad that you can rearrange, with diagonal assist, haptics, turbo buttons, tap-to-hold L / R and four colour styles. Bluetooth and USB controllers are detected and can be remapped, with quick-save / quick-load buttons, 2 players, or up to 5 with the multitap. Light-gun games: touch the picture to aim and fire. Mouse games: slide and tap on the picture. Browse your library with a controller too, and the home screen puts the game you played last one tap away, right where you left off. Phones, tablets, foldables and handhelds are all supported.
>
> Your files, as they are. Plays .sfc, .smc, .fig and .swc game files, also inside .zip or .7z archives. Cheat files from RetroArch and Snes9x (.cht) import in one tap.
>
> Translations and ROM hacks. Add a .ips, .bps or .ups patch to any game and it's applied as the game starts. Your original file is never changed, and the patched game keeps its own saves.
>
> Saves that follow you. Point 16-Bit Den at a folder that Syncthing, FolderSync or your cloud-drive app keeps in sync, and battery saves move between your phone, PC and handheld automatically. 16-Bit Den itself never uploads your saves.
>
> Your saves, safe. In-game saves reach your phone's storage within seconds (written safely, so a dead battery can't corrupt them) and are never overwritten by rewinds or save states. An auto-save keeps your exact spot whenever you leave the app. Clock cartridges keep their time.
>
> Everything included, one price. No in-app purchases, no subscription. Rewind, 2×/4× fast-forward, CRT and LCD shaders, 8:7, 4:3 or stretch-to-fill and integer scaling, picture size and position for clip-on controllers and foldables, game volume and a Bluetooth-headphones mode, unlimited save states with thumbnails, cheat codes, and .srm export/import and backup for PC emulators.
>
> Optional cover art download; no ads, no tracking, no accounts. Only a game's name is sent, to fetch its cover picture, and you can turn it off at any time. Your games and saves never leave your phone.
>
> 16-Bit Den comes with no games. Play only game files you own and made yourself from your own cartridges. You choose a folder with Android's file picker, so no storage permission is needed.
>
> Free software: the app is GPLv3. Full source code is available at github.com/quillandcell-commits/16-bit-den.
>
> Part of the Den family of emulators from Quill and Cell: no ads, no tracking, bring your own games.
>
> 16-Bit Den is not affiliated with, endorsed by, or sponsored by Nintendo. Trademarks belong to their owners.

### Trademark rules (avoid takedowns)
* Don't use "Nintendo", "Super Nintendo", "SNES" or "Super Famicom" in the **title, icon, or screenshots**.
* The description may mention SNES only factually ("plays SNES game files you own"), and only once if at all.
  The draft above avoids the term entirely; that is the safest choice.
* Screenshots: show only the **CC0 test pattern ROM**, homebrew you have rights to, the library with
  generic names, the Quick Menu, the layout editor and the Pro sheet. **No commercial game footage and no box art.**
* No controller artwork that copies a console's real controller (the icon is our own house and pad).

## Policy forms
* **Data safety (from v1.1.0):** the app now has INTERNET + ACCESS_NETWORK_STATE, used ONLY for the optional
  cover art download (covers/CoverDownloader.kt; NetworkUseTest fails the build if anything else uses the network).
  A download sends only a game's No-Intro name, inside the picture URL, to raw.githubusercontent.com over HTTPS.
  Declared conservatively in Play Console as:
  * Does your app collect or share any of the required user data types? **Yes**
  * Is all of the user data collected by your app encrypted in transit? **Yes**
  * Do you provide a way for users to request that their data is deleted? **No** (nothing is stored by us)
  * Data type: **App activity → Other user-generated content** (names of games in the library, sent to fetch cover pictures)
    * Collected: **Yes** · Shared: **No** · Processed ephemerally: **Yes** · Required or optional: **Optional (users can turn it off)**
    * Purpose: **App functionality**
  Purchases are handled by Google Play before download.
* **Content rating (IARC):** utility/emulator with no built-in content. Answer "No" to the violence, sexual content and
  gambling questions, and say the app has no user interaction or chat. Expect Everyone / PEGI 3.
* **Ads:** "No, my app does not contain ads."
* **Target audience:** 13+ (do not select under-13; avoids Families policy).
* **App access:** no login. Every feature is reachable without special access.
* **Privacy policy URL:** https://quillandcell.com/16-bit-den/privacy/ (page: `docs/privacy-16-bit-den.html`).

## In-app product (freemium flavor only — NOT used: v1.0 ships the paid edition)
1. Upload a signed `bundleFreemiumRelease` AAB to the **Internal testing** track first (products can't be created until
   an AAB with the billing permission is uploaded).
2. Monetize → Products → **In-app products** → Create: ID `pro_unlock` (must match `PRO_PRODUCT_ID`), name
   "16-Bit Den Pro", price **$4.99 USD**. Activate it.
3. Setup → **License testing**: add tester Gmail addresses. Testers buy with test cards and are never charged.
   Use "Test card, always approves", "…declines" and "Slow test card" (pending purchase) to cover all paths.

## GPLv3 compliance checklist (each release)
* [ ] Tag the exact release commit in `github.com/quillandcell-commits/16-bit-den` (e.g. `v1.0.0`), public.
* [ ] Repository includes: `third_party/` (bsnes at 63ee22f + patches 0001/0002, Oboe, LZ4), build files,
      `LICENSE` (GPLv3), and instructions to build (`./gradlew bundlePaidRelease` needs no secrets).
* [ ] In-app: ⋮ → **Open source licenses** shows the full GPLv3 text, Apache-2.0, NOTICES and the source link.
* [ ] Store description has the source link (above).
* [ ] `keystore.properties` and `*.jks` are **not** in the repo (`.gitignore` covers both).
* [ ] Play App Signing is fine with GPLv3: the source, not the signing key, is what must be shared.

### Open question for a lawyer (not legal advice)
bsnes is GPLv3. The **freemium** flavor links Google's proprietary Play Billing library into the same app.
Many GPL apps on Play do this, but whether it fits GPLv3's "system library"/aggregation rules is debated,
and the bsnes authors have not granted a linking exception. The **paid** flavor contains no proprietary SDK at all
and has no such question. **Decision (Dec 8, 2026): v1.0 ships the paid edition (`bundlePaidRelease`).**

## Release notes (paste into Play Console → "What's new in this version")

### 1.1.0 (versionCode 18): every language is in `store/whatsnew_1.1.0.txt` (Play's <lang> tag format)
New: grid and list library views, search, sorting and automatic cover art. Covers come from your own pictures,
same-named images next to your games, or an optional download (only game names are sent; you can turn it off).
Long-press a game to set or reset its cover.

### 1.0.1 (versionCode 16)
Added a link to Cartridge Den, our emulator for your .gba, .gbc and .gb games.
Save-state pictures now fill their cards, and the Home screen tiles no longer cut off their names.

