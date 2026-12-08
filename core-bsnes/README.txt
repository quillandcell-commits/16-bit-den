core-bsnes
==========

This module builds ONE thing: libbsnes_libretro.so, the bsnes Super Nintendo emulator core
(libretro port), from the source in ../third_party/bsnes.

* License: GNU General Public License v3 (see ../LICENSE and ../third_party/bsnes/LICENSE.txt).
* Upstream: https://github.com/libretro/bsnes  (commit 63ee22f7af8f5d1ada295c2c98fd7bf261fa62a7)
* Our only change: ../third_party/patches/0001-flush-sram.patch (adds retro_bsnes_flush_sram,
  so battery saves are written to disk when the app pauses).
* No Snes9x code, ROMs, BIOS/firmware files or box art are in this repository.

The app never links against this library. Its JNI frontend (app/src/main/cpp) opens it with
dlopen() and uses only the public libretro C API.
