third_party/bsnes
-----------------
The bsnes emulator source (libretro port), GPLv3.

  Upstream:  https://github.com/libretro/bsnes
  Commit:    63ee22f7af8f5d1ada295c2c98fd7bf261fa62a7 (Sep 4, 2026)
  Included:  bsnes/ (minus the standalone desktop UI, target-bsnes), libco/, nall/, licenses.
  Patched:   patches/0001-flush-sram.patch   (writes .srm on pause)
             patches/0002-sram-regions.patch (lists battery RAM for the rewind save guard)
             patches/0003-atomic-saves-and-rtc.patch (.srm written via .tmp + rename; keeps
                                                     the S-RTC / SPC7110 clock in <game>.rtc)
             All three are already applied to the copy here.

It must stay in the project: the app is built from it, and GPLv3 requires it to be included
when you publish the app's source code.

Licenses inside: bsnes (GPLv3), libco + nall (ISC), bsnes/gb = SameBoy (MIT),
bsnes/target-libretro/libretro.h (MIT).

To update bsnes later: download the newest ZIP from https://github.com/libretro/bsnes, replace
the folders listed above, delete bsnes/target-bsnes, re-apply the patch, and update the commit
line here and in app/src/main/assets/licenses/NOTICES.txt.

third_party/oboe
----------------
Google's Oboe audio library, Apache License 2.0.

  Upstream:  https://github.com/google/oboe
  Version:   1.10.0 (commit a81bb9f87d4105b84b682685d3bfbb5beca371d1)
  Included:  CMakeLists.txt, include/, src/, LICENSE (unmodified).

Built from source by app/src/main/cpp/CMakeLists.txt instead of the com.google.oboe AAR,
because AGP's Prefab tool fails under Android Studio's bundled JDK 25.

third_party/lz4
---------------
LZ4 compression (rewind history), BSD 2-Clause.

  Upstream:  https://github.com/lz4/lz4
  Version:   1.10.0 (commit ebb370ca83af193212df4dcbadcc5d87bc0de2f0)
  Included:  lib/lz4.c, lib/lz4.h, LICENSE (unmodified).
