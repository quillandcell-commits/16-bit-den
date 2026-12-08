# ---------------------------------------------------------------------------------------------
# core-bsnes: builds the UNMODIFIED-except-one-patch bsnes libretro core as its own shared
# library, libbsnes_libretro.so.
#
# License: GPLv3 (bsnes). This module contains no app code. The app's JNI frontend loads this
# library at runtime with dlopen() and talks to it only through the public libretro C API.
#
# The same file is reused by native-tests/ to build the core on a desktop PC for host tests.
# ---------------------------------------------------------------------------------------------
cmake_minimum_required(VERSION 3.22.1)
project(bsnes_libretro C CXX)

if(NOT DEFINED BSNES_DIR)
    set(BSNES_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/bsnes")
endif()
get_filename_component(BSNES_DIR "${BSNES_DIR}" ABSOLUTE)
if(NOT EXISTS "${BSNES_DIR}/bsnes/target-libretro/libretro.cpp")
    message(FATAL_ERROR "bsnes source not found at ${BSNES_DIR} (see third_party/README.txt)")
endif()

set(SFC "${BSNES_DIR}/bsnes/sfc")
set(GBC "${BSNES_DIR}/bsnes/gb/Core")

# Same source list as upstream's own Android build (bsnes/target-libretro/jni/Android.mk).
# bsnes uses "unity" files: each .cpp below #includes the rest of its component.
set(BSNES_SOURCES
    ${BSNES_DIR}/bsnes/target-libretro/libretro.cpp
    ${BSNES_DIR}/bsnes/emulator/emulator.cpp
    ${BSNES_DIR}/bsnes/filter/filter.cpp
    ${BSNES_DIR}/bsnes/lzma/lzma.cpp
    ${SFC}/interface/interface.cpp
    ${SFC}/system/system.cpp
    ${SFC}/controller/controller.cpp
    ${SFC}/cartridge/cartridge.cpp
    ${SFC}/memory/memory.cpp
    ${SFC}/cpu/cpu.cpp
    ${SFC}/smp/smp.cpp
    ${SFC}/dsp/dsp.cpp
    ${SFC}/ppu/ppu.cpp
    ${SFC}/ppu-fast/ppu.cpp
    ${SFC}/expansion/expansion.cpp
    ${SFC}/coprocessor/coprocessor.cpp
    ${SFC}/slot/slot.cpp
    ${BSNES_DIR}/bsnes/processor/arm7tdmi/arm7tdmi.cpp
    ${BSNES_DIR}/bsnes/processor/spc700/spc700.cpp
    ${BSNES_DIR}/bsnes/processor/wdc65816/wdc65816.cpp
    ${BSNES_DIR}/libco/libco.c
    # Super Game Boy support (SameBoy, MIT licensed) is part of the libretro core build.
    ${GBC}/apu.c ${GBC}/camera.c ${GBC}/display.c ${GBC}/gb.c ${GBC}/joypad.c
    ${GBC}/mbc.c ${GBC}/memory.c ${GBC}/printer.c ${GBC}/random.c ${GBC}/rewind.c
    ${GBC}/save_state.c ${GBC}/sgb.c ${GBC}/sm83_cpu.c ${GBC}/symbol_hash.c ${GBC}/timing.c
)

add_library(bsnes_libretro SHARED ${BSNES_SOURCES})

set_target_properties(bsnes_libretro PROPERTIES
    CXX_STANDARD 17
    CXX_STANDARD_REQUIRED ON
    POSITION_INDEPENDENT_CODE ON
    PREFIX "lib"
    OUTPUT_NAME "bsnes_libretro")

target_include_directories(bsnes_libretro PRIVATE
    ${BSNES_DIR} ${BSNES_DIR}/bsnes ${BSNES_DIR}/bsnes/gb ${SFC})

target_compile_definitions(bsnes_libretro PRIVATE
    __LIBRETRO__ GB_INTERNAL DISABLE_DEBUGGER SFC_LAGFIX
    STDC_HEADERS __STDC_LIMIT_MACROS)

if(ANDROID)
    target_compile_definitions(bsnes_libretro PRIVATE PLATFORM_ANDROID)
endif()

# Always optimize the core, even in Debug builds: an unoptimized bsnes is far too slow to play.
target_compile_options(bsnes_libretro PRIVATE
    -O3 -fomit-frame-pointer -fno-strict-aliasing
    $<$<COMPILE_LANGUAGE:CXX>:-fexceptions -frtti>
    -Wno-narrowing -w)

# Only the libretro API (retro_*) is exported, exactly like upstream.
target_link_options(bsnes_libretro PRIVATE
    "-Wl,--version-script=${BSNES_DIR}/bsnes/target-libretro/link.T")

if(ANDROID)
    find_library(log-lib log)
    target_link_libraries(bsnes_libretro ${log-lib})
    # 16 KB page-size alignment, required for Play uploads targeting Android 15+.
    target_link_options(bsnes_libretro PRIVATE "-Wl,-z,max-page-size=16384")
else()
    target_link_libraries(bsnes_libretro dl pthread)
endif()
