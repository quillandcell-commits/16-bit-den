// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#include "state_file.h"

#include <cstdio>
#include <cstring>

namespace den {

namespace {
constexpr char kMagic[4] = {'D', 'E', 'N', '1'};
constexpr uint32_t kVersion = 1;
constexpr uint64_t kMaxState = 64u * 1024u * 1024u;  // sanity limit (bsnes states are ~300 KB)
}  // namespace

bool writeStateFile(const std::string& path, const std::vector<uint8_t>& state, std::string& error) {
    const std::string tmp = path + ".tmp";
    FILE* f = std::fopen(tmp.c_str(), "wb");
    if (!f) {
        error = "can't create " + tmp;
        return false;
    }
    const uint64_t size = state.size();
    bool ok = std::fwrite(kMagic, 1, 4, f) == 4 &&
              std::fwrite(&kVersion, sizeof(kVersion), 1, f) == 1 &&
              std::fwrite(&size, sizeof(size), 1, f) == 1 &&
              std::fwrite(state.data(), 1, state.size(), f) == state.size();
    ok = (std::fflush(f) == 0) && ok;
    ok = (std::fclose(f) == 0) && ok;
    if (!ok || std::rename(tmp.c_str(), path.c_str()) != 0) {
        std::remove(tmp.c_str());
        error = "couldn't write the save state (storage full?)";
        return false;
    }
    return true;
}

bool readStateFile(const std::string& path, std::vector<uint8_t>& state, std::string& error) {
    FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) {
        error = "save state not found";
        return false;
    }
    char magic[4];
    uint32_t version = 0;
    uint64_t size = 0;
    bool ok = std::fread(magic, 1, 4, f) == 4 && std::memcmp(magic, kMagic, 4) == 0 &&
              std::fread(&version, sizeof(version), 1, f) == 1 && version == kVersion &&
              std::fread(&size, sizeof(size), 1, f) == 1 && size > 0 && size <= kMaxState;
    if (ok) {
        state.resize(static_cast<size_t>(size));
        ok = std::fread(state.data(), 1, state.size(), f) == state.size();
    }
    std::fclose(f);
    if (!ok) error = "this save state file is damaged or from another app";
    return ok;
}

}  // namespace den
