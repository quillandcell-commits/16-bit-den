// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// Save-state files: a small header + the core's serialized state.
//   offset 0  "DEN1"            magic
//   offset 4  uint32 version    (1)
//   offset 8  uint64 size       bytes of state that follow
//   offset 16 state bytes
// Written to "<path>.tmp" and renamed, so a crash mid-write never leaves a broken file.
#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace den {

bool writeStateFile(const std::string& path, const std::vector<uint8_t>& state, std::string& error);
bool readStateFile(const std::string& path, std::vector<uint8_t>& state, std::string& error);

}  // namespace den
