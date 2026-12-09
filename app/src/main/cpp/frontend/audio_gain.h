// 16-Bit Den - game volume (pure math: host-tested; runs on the real-time audio thread).
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <cstring>

namespace den {

// Volume slider 0-100 % to a Q15 gain. Squared, because ears hear loudness roughly that way:
// 50 % on the slider sounds about half as loud, not barely quieter.
inline int32_t volumeToGainQ15(int percent) {
    const int32_t p = std::clamp(percent, 0, 100);
    return p * p * 32768 / 10000;
}

// Scales interleaved samples in place. No allocation, no locks.
inline void applyGainQ15(int16_t* samples, size_t count, int32_t gainQ15) {
    if (gainQ15 >= 32768) return;
    if (gainQ15 <= 0) {
        std::memset(samples, 0, count * sizeof(int16_t));
        return;
    }
    for (size_t i = 0; i < count; ++i) {
        samples[i] = static_cast<int16_t>((static_cast<int32_t>(samples[i]) * gainQ15) >> 15);
    }
}

}  // namespace den
