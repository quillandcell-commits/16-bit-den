# ---------------------------------------------------------------------------------------------
# libdenfrontend.so: the app's own native code (libretro frontend + Oboe audio + GLES video +
# JNI). It does NOT compile or link the emulator core: it dlopen()s libbsnes_libretro.so,
# which the :core-bsnes module builds and packages.
# ---------------------------------------------------------------------------------------------
cmake_minimum_required(VERSION 3.22.1)
project(denfrontend C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Oboe 1.10.0 (Apache 2.0), built from source in third_party/oboe. Building it ourselves avoids
# AGP's Prefab tool, which fails under Android Studio's JDK 25.
set(OBOE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/oboe")
add_subdirectory(${OBOE_DIR} oboe_build EXCLUDE_FROM_ALL)
# Oboe adds -Werror to Debug builds; a harmless new compiler warning must not break our build.
get_target_property(OBOE_OPTS oboe COMPILE_OPTIONS)
list(REMOVE_ITEM OBOE_OPTS "$<$<CONFIG:DEBUG>:-Werror>")
set_target_properties(oboe PROPERTIES COMPILE_OPTIONS "${OBOE_OPTS}")

# LZ4 1.10.0 (BSD 2-clause), compresses rewind snapshots.
set(LZ4_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/lz4")

add_library(denfrontend SHARED
    frontend/core_api.cpp
    frontend/libretro_host.cpp
    frontend/emu_loop.cpp
    frontend/rewind_buffer.cpp
    frontend/state_file.cpp
    ${LZ4_DIR}/lz4.c
    android/audio_output.cpp
    android/gl_renderer.cpp
    android/jni_bridge.cpp)

target_include_directories(denfrontend PRIVATE frontend android ${LZ4_DIR})
target_compile_options(denfrontend PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter)

find_library(log-lib log)
target_link_libraries(denfrontend oboe GLESv3 dl ${log-lib})

# 16 KB page-size alignment, required for Play uploads targeting Android 15+.
target_link_options(denfrontend PRIVATE "-Wl,-z,max-page-size=16384")
