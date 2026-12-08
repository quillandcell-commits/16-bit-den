// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// FrameBuffer: triple buffer of RGB565 video frames between the emulation thread (writer)
// and the GL render thread (reader). Neither side ever waits on the other: the writer always
// has a free slot, and the reader always gets the newest finished frame.
#pragma once

#include <atomic>
#include <cstdint>
#include <cstring>
#include <vector>

namespace den {

struct Frame {
    static constexpr int kMaxWidth = 512;
    static constexpr int kMaxHeight = 480;
    std::vector<uint16_t> pixels = std::vector<uint16_t>(kMaxWidth * kMaxHeight);  // RGB565, tightly packed
    int width = 0;
    int height = 0;
    uint64_t serial = 0;  // increases by one for every new frame
};

class FrameBuffer {
public:
    // ---- writer (emulation thread) ----
    Frame& backFrame() { return slots_[back_]; }

    void publish() {
        slots_[back_].serial = ++serial_;
        // Swap back <-> middle, and flag the middle as fresh.
        int oldMiddle = middle_.exchange(back_ | kFreshBit, std::memory_order_acq_rel);
        back_ = oldMiddle & kIndexMask;
    }

    // ---- reader (render thread) ----
    // Returns the newest frame, or nullptr if nothing new arrived since the last call.
    const Frame* acquireNewest() {
        if ((middle_.load(std::memory_order_acquire) & kFreshBit) == 0) return nullptr;
        int oldMiddle = middle_.exchange(front_, std::memory_order_acq_rel);
        front_ = oldMiddle & kIndexMask;
        return &slots_[front_];
    }

    // ---- writer thread only ----
    // The most recently published frame (or nullptr before the first one). The reader never
    // writes to a slot, so this is safe to read from the writer thread while the reader runs.
    const Frame* newestPublished() const {
        const Frame* best = nullptr;
        for (int i = 0; i < 3; ++i) {
            if (i == back_ || slots_[i].serial == 0) continue;
            if (!best || slots_[i].serial > best->serial) best = &slots_[i];
        }
        return best;
    }

    // Last frame handed to the reader (valid until the next acquireNewest()).
    const Frame& frontFrame() const { return slots_[front_]; }

private:
    static constexpr int kFreshBit = 0x4;
    static constexpr int kIndexMask = 0x3;
    Frame slots_[3];
    int back_ = 0;
    int front_ = 1;
    std::atomic<int> middle_{2};
    uint64_t serial_ = 0;
};

}  // namespace den
