// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#include "core_api.h"

#include <dlfcn.h>

namespace den {

namespace {
template <typename T>
bool bind(void* handle, const char* name, T& out, std::string& error, bool required = true) {
    out = reinterpret_cast<T>(dlsym(handle, name));
    if (!out && required) {
        error = std::string("core is missing symbol ") + name;
        return false;
    }
    return true;
}
}  // namespace

bool CoreApi::open(const std::string& libraryPath, std::string& error) {
    close();
    handle = dlopen(libraryPath.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!handle) {
        const char* why = dlerror();
        error = "dlopen failed: " + std::string(why ? why : "unknown error");
        return false;
    }
    bool ok = bind(handle, "retro_init", init, error) &&
              bind(handle, "retro_deinit", deinit, error) &&
              bind(handle, "retro_api_version", api_version, error) &&
              bind(handle, "retro_get_system_info", get_system_info, error) &&
              bind(handle, "retro_get_system_av_info", get_system_av_info, error) &&
              bind(handle, "retro_set_environment", set_environment, error) &&
              bind(handle, "retro_set_video_refresh", set_video_refresh, error) &&
              bind(handle, "retro_set_audio_sample", set_audio_sample, error) &&
              bind(handle, "retro_set_audio_sample_batch", set_audio_sample_batch, error) &&
              bind(handle, "retro_set_input_poll", set_input_poll, error) &&
              bind(handle, "retro_set_input_state", set_input_state, error) &&
              bind(handle, "retro_set_controller_port_device", set_controller_port_device, error) &&
              bind(handle, "retro_reset", reset, error) &&
              bind(handle, "retro_run", run, error) &&
              bind(handle, "retro_serialize_size", serialize_size, error) &&
              bind(handle, "retro_serialize", serialize, error) &&
              bind(handle, "retro_unserialize", unserialize, error) &&
              bind(handle, "retro_cheat_reset", cheat_reset, error) &&
              bind(handle, "retro_cheat_set", cheat_set, error) &&
              bind(handle, "retro_load_game", load_game, error) &&
              bind(handle, "retro_unload_game", unload_game, error) &&
              bind(handle, "retro_get_region", get_region, error) &&
              bind(handle, "retro_bsnes_flush_sram", bsnes_flush_sram, error, /*required=*/false) &&
              bind(handle, "retro_bsnes_sram_regions", bsnes_sram_regions, error, /*required=*/false);
    if (!ok) {
        close();
        return false;
    }
    if (api_version() != RETRO_API_VERSION) {
        error = "core uses an unsupported libretro API version";
        close();
        return false;
    }
    return true;
}

void CoreApi::close() {
    if (handle) dlclose(handle);
    *this = CoreApi{};
}

}  // namespace den
