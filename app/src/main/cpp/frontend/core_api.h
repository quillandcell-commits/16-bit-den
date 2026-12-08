// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// CoreApi: loads a libretro core (.so) with dlopen() and resolves its C entry points.
// The app never links against the core at build time; this keeps the GPL core in its own
// module (:core-bsnes) and lets a different core be swapped in later.
#pragma once

#include <string>
#include "libretro.h"

namespace den {

struct CoreApi {
    void* handle = nullptr;

    void (*init)() = nullptr;
    void (*deinit)() = nullptr;
    unsigned (*api_version)() = nullptr;
    void (*get_system_info)(retro_system_info*) = nullptr;
    void (*get_system_av_info)(retro_system_av_info*) = nullptr;
    void (*set_environment)(retro_environment_t) = nullptr;
    void (*set_video_refresh)(retro_video_refresh_t) = nullptr;
    void (*set_audio_sample)(retro_audio_sample_t) = nullptr;
    void (*set_audio_sample_batch)(retro_audio_sample_batch_t) = nullptr;
    void (*set_input_poll)(retro_input_poll_t) = nullptr;
    void (*set_input_state)(retro_input_state_t) = nullptr;
    void (*set_controller_port_device)(unsigned, unsigned) = nullptr;
    void (*reset)() = nullptr;
    void (*run)() = nullptr;
    size_t (*serialize_size)() = nullptr;
    bool (*serialize)(void*, size_t) = nullptr;
    bool (*unserialize)(const void*, size_t) = nullptr;
    void (*cheat_reset)() = nullptr;
    void (*cheat_set)(unsigned, bool, const char*) = nullptr;
    bool (*load_game)(const retro_game_info*) = nullptr;
    void (*unload_game)() = nullptr;
    unsigned (*get_region)() = nullptr;

    // bsnes-only extension added by third_party/patches/0001-flush-sram.patch (may be null
    // for other cores; the frontend then only saves SRAM when the game is unloaded).
    void (*bsnes_flush_sram)() = nullptr;
    // From third_party/patches/0002-sram-regions.patch: lists battery-backed memory blocks.
    unsigned (*bsnes_sram_regions)(void** data, size_t* sizes, unsigned max) = nullptr;

    // Returns false and fills `error` if the library or a required symbol is missing.
    bool open(const std::string& libraryPath, std::string& error);
    void close();
    bool isOpen() const { return handle != nullptr; }
};

}  // namespace den
