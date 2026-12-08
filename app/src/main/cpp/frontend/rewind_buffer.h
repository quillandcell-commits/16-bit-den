// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// RewindBuffer: history of save-state snapshots for "hold to rewind", in a fixed memory budget.
//
// Each snapshot is stored as the XOR of itself with the previous snapshot, compressed with LZ4.
// Consecutive SNES states differ in only a few KB, so the XOR is almost all zeros and
// compresses ~20-100x. Because XOR undoes itself, stepping back is just
//     current ^= decompress(newest delta); drop newest delta
// so no keyframes are needed, and the OLDEST deltas can be dropped freely when the byte budget
// is reached (we only ever walk backwards from the newest state).
//
// Single-threaded: used only on the emulation thread.
#pragma once

#include <cstddef>
#include <cstdint>
#include <deque>
#include <vector>

namespace den {

class RewindBuffer {
public:
    explicit RewindBuffer(size_t byteBudget = 32u * 1024u * 1024u) : budget_(byteBudget) {}

    void setByteBudget(size_t bytes);
    void clear();

    // Records the newest state. The first call (or a size change) only sets the baseline.
    void push(const uint8_t* state, size_t size);

    // Moves one snapshot back in time. On success `state` points at that older state (valid
    // until the next call) and true is returned; false when no older snapshot is left.
    bool stepBack(const uint8_t*& state, size_t& size);

    size_t snapshotsAvailable() const { return deltas_.size(); }
    size_t bytesUsed() const { return bytes_; }
    size_t byteBudget() const { return budget_; }

private:
    void evictToBudget();

    size_t budget_;
    size_t bytes_ = 0;
    std::vector<uint8_t> current_;   // newest state, uncompressed
    std::vector<uint8_t> scratch_;   // XOR / decompression workspace
    std::vector<char> compressBuf_;  // LZ4 output workspace
    std::deque<std::vector<uint8_t>> deltas_;  // compressed XOR deltas, back() = newest
};

}  // namespace den
