// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// AudioRing: lock-free single-producer / single-consumer ring of interleaved stereo int16
// frames. Producer = emulation thread (core's audio callback). Consumer = the Oboe audio
// callback (real-time thread: no locks, no allocation).
#pragma once

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <vector>

namespace den {

class AudioRing {
public:
    // capacityFrames is rounded up to a power of two.
    explicit AudioRing(size_t capacityFrames = 16384) {
        size_t cap = 1;
        while (cap < capacityFrames) cap <<= 1;
        capacity_ = cap;
        mask_ = cap - 1;
        data_.assign(cap * 2, 0);
    }

    size_t capacityFrames() const { return capacity_; }

    size_t availableFrames() const {
        return writePos_.load(std::memory_order_acquire) - readPos_.load(std::memory_order_acquire);
    }

    // Producer side. Writes as many frames as fit; the rest are dropped (returns frames written).
    size_t write(const int16_t* interleaved, size_t frames) {
        const size_t w = writePos_.load(std::memory_order_relaxed);
        const size_t r = readPos_.load(std::memory_order_acquire);
        const size_t space = capacity_ - (w - r);
        const size_t n = std::min(frames, space);
        for (size_t i = 0; i < n; ++i) {
            const size_t idx = ((w + i) & mask_) * 2;
            data_[idx] = interleaved[i * 2];
            data_[idx + 1] = interleaved[i * 2 + 1];
        }
        writePos_.store(w + n, std::memory_order_release);
        droppedFrames_.fetch_add(frames - n, std::memory_order_relaxed);
        return n;
    }

    // Consumer side. Reads up to `frames`; pads the remainder with silence (returns frames read).
    size_t read(int16_t* out, size_t frames) {
        const size_t r = readPos_.load(std::memory_order_relaxed);
        const size_t w = writePos_.load(std::memory_order_acquire);
        const size_t n = std::min(frames, w - r);
        for (size_t i = 0; i < n; ++i) {
            const size_t idx = ((r + i) & mask_) * 2;
            out[i * 2] = data_[idx];
            out[i * 2 + 1] = data_[idx + 1];
        }
        if (n < frames) {
            std::memset(out + n * 2, 0, (frames - n) * 2 * sizeof(int16_t));
            underrunFrames_.fetch_add(frames - n, std::memory_order_relaxed);
        }
        readPos_.store(r + n, std::memory_order_release);
        return n;
    }

    // Only safe while neither side is running (e.g. when loading a game).
    void clear() {
        readPos_.store(writePos_.load(std::memory_order_acquire), std::memory_order_release);
    }

    // Total frames the consumer has ever read: lets the producer tell "output is alive and
    // draining" from "output stopped".
    size_t totalRead() const { return readPos_.load(std::memory_order_acquire); }

    uint64_t droppedFrames() const { return droppedFrames_.load(std::memory_order_relaxed); }
    uint64_t underrunFrames() const { return underrunFrames_.load(std::memory_order_relaxed); }

private:
    size_t capacity_ = 0;
    size_t mask_ = 0;
    std::vector<int16_t> data_;
    alignas(64) std::atomic<size_t> writePos_{0};
    alignas(64) std::atomic<size_t> readPos_{0};
    std::atomic<uint64_t> droppedFrames_{0};
    std::atomic<uint64_t> underrunFrames_{0};
};

}  // namespace den
