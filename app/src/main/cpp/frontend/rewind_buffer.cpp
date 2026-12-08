// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#include "rewind_buffer.h"

#include <cstring>

#include "lz4.h"

namespace den {

void RewindBuffer::setByteBudget(size_t bytes) {
    budget_ = bytes;
    evictToBudget();
}

void RewindBuffer::clear() {
    deltas_.clear();
    bytes_ = 0;
    current_.clear();
}

void RewindBuffer::push(const uint8_t* state, size_t size) {
    if (current_.size() != size) {  // first snapshot, or the core's state size changed
        clear();
        current_.assign(state, state + size);
        return;
    }
    // XOR against the previous state, 8 bytes at a time (memcpy keeps it alignment-safe).
    scratch_.resize(size);
    size_t i = 0;
    for (; i + 8 <= size; i += 8) {
        uint64_t a, b;
        std::memcpy(&a, state + i, 8);
        std::memcpy(&b, current_.data() + i, 8);
        a ^= b;
        std::memcpy(scratch_.data() + i, &a, 8);
    }
    for (; i < size; ++i) scratch_[i] = state[i] ^ current_[i];

    const int bound = LZ4_compressBound(static_cast<int>(size));
    compressBuf_.resize(static_cast<size_t>(bound));
    const int written = LZ4_compress_default(reinterpret_cast<const char*>(scratch_.data()), compressBuf_.data(),
                                             static_cast<int>(size), bound);
    if (written <= 0) return;  // can't happen with a correct bound; skip this snapshot if it does

    deltas_.emplace_back(compressBuf_.begin(), compressBuf_.begin() + written);
    bytes_ += static_cast<size_t>(written);
    std::memcpy(current_.data(), state, size);
    evictToBudget();
}

bool RewindBuffer::stepBack(const uint8_t*& state, size_t& size) {
    if (deltas_.empty()) return false;
    const std::vector<uint8_t>& delta = deltas_.back();
    scratch_.resize(current_.size());
    const int n = LZ4_decompress_safe(reinterpret_cast<const char*>(delta.data()),
                                      reinterpret_cast<char*>(scratch_.data()),
                                      static_cast<int>(delta.size()), static_cast<int>(scratch_.size()));
    if (n != static_cast<int>(current_.size())) {  // corrupt (should never happen): drop history
        clear();
        return false;
    }
    for (size_t i = 0; i < current_.size(); ++i) current_[i] ^= scratch_[i];
    bytes_ -= delta.size();
    deltas_.pop_back();
    state = current_.data();
    size = current_.size();
    return true;
}

void RewindBuffer::evictToBudget() {
    while (bytes_ > budget_ && !deltas_.empty()) {
        bytes_ -= deltas_.front().size();
        deltas_.pop_front();
    }
}

}  // namespace den
