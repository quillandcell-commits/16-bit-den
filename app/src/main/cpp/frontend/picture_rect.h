// 16-Bit Den - where the game picture goes on the screen (pure math, no GL: host-tested).
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
//   * aspect: 8:7 square pixels, 4:3 TV shape, or Stretch (fill the whole screen in landscape;
//     in portrait, the full width at 4:3 so the touch controls keep their space below)
//   * integer scaling: every console pixel the same size (ignored by Stretch)
//   * size: 50-100 % of the largest picture that fits
//   * position: 0 = against the top, 0.5 = centred, 1 = against the bottom of the free space
//     (clip-on controllers cover part of the screen; foldable users like the top half)
#pragma once

#include <algorithm>
#include <cmath>

namespace den {

// Values match the Kotlin AspectMode enum.
enum class AspectMode : int { PixelPerfect8x7 = 0, Crt4x3 = 1, Stretch = 2 };

struct PictureRect {
    int x = 0;  // from the left
    int top = 0;  // from the top (Android order; GL wants surfaceH - top - h)
    int w = 0;
    int h = 0;
};

inline PictureRect computePictureRect(int surfaceW, int surfaceH, int frameW, int frameH, AspectMode aspect,
                                      bool integerScale, int sizePercent, float position) {
    PictureRect r;
    if (surfaceW <= 0 || surfaceH <= 0 || frameW <= 0 || frameH <= 0) return r;
    const double size = std::clamp(sizePercent, 50, 100) / 100.0;
    const double pos = std::clamp(static_cast<double>(position), 0.0, 1.0);

    double w, h;
    if (aspect == AspectMode::Stretch) {
        if (surfaceW >= surfaceH) {
            w = surfaceW;
            h = surfaceH;
        } else {
            w = surfaceW;
            h = std::min<double>(surfaceH, surfaceW * 3.0 / 4.0);
        }
        w *= size;
        h *= size;
    } else {
        // Logical SNES resolution: hi-res (512 wide) and interlaced (448+ tall) frames are 2x.
        const double logicalW = frameW > 256 ? frameW / 2.0 : frameW;
        const double logicalH = frameH > 240 ? frameH / 2.0 : frameH;
        const double displayW = aspect == AspectMode::Crt4x3 ? logicalH * 4.0 / 3.0 : logicalW;
        const double displayH = logicalH;
        double scale = std::min(surfaceW / displayW, surfaceH / displayH) * size;
        if (integerScale && scale >= 1.0) scale = std::floor(scale);
        w = displayW * scale;
        h = displayH * scale;
    }
    r.w = static_cast<int>(std::lround(w));
    r.h = static_cast<int>(std::lround(h));
    r.x = (surfaceW - r.w) / 2;
    r.top = static_cast<int>(std::lround((surfaceH - r.h) * pos));
    return r;
}

}  // namespace den
