// 16-Bit Den - OpenGL ES 3.0 video output.
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// Draws the newest emulator frame on a GLSurfaceView, with:
//   * aspect ratio: 8:7 (square pixels, what the SNES actually renders), 4:3 (CRT TV shape) or Stretch
//   * picture size and position (see picture_rect.h)
//   * integer scaling (every SNES pixel is the same size on screen: perfectly crisp)
//   * shader pack: Pixel-perfect, Sharp Bilinear, Subtle CRT scanlines, LCD grid
//
// Threading: setters are called from the UI thread and only store atomics; every GL call
// (including compiling and switching shader programs) happens on the GL render thread.
#pragma once

#include <GLES3/gl3.h>

#include <atomic>
#include <cstdint>

#include "frame_buffer.h"
#include "picture_rect.h"

namespace den {

// Values match the Kotlin ShaderMode enum.
enum class ShaderMode : int { Pixel = 0, SharpBilinear = 1, CrtScanlines = 2, LcdGrid = 3 };

class GlRenderer {
public:
    void onSurfaceCreated();
    void onSurfaceChanged(int width, int height);
    void draw(FrameBuffer& frames);

    // Called from the UI thread; read on the GL thread.
    void setAspectMode(AspectMode mode) { aspect_.store(mode); }
    void setIntegerScale(bool on) { integerScale_.store(on); }
    void setShader(ShaderMode mode) { shader_.store(mode); }
    // sizePercent 50-100; position 0 = top, 0.5 = centre, 1 = bottom.
    void setPicturePlacement(int sizePercent, float position) {
        sizePercent_.store(sizePercent);
        position_.store(position);
    }

    // Where the picture was last drawn, in surface pixels from the top-left: x, y, w, h.
    // Any thread (touch aiming for the Super Scope and mouse).
    void lastViewport(int out[4]) const {
        const uint64_t v = viewport_.load(std::memory_order_relaxed);
        out[0] = static_cast<int>(v & 0xFFFF);
        out[1] = static_cast<int>((v >> 16) & 0xFFFF);
        out[2] = static_cast<int>((v >> 32) & 0xFFFF);
        out[3] = static_cast<int>((v >> 48) & 0xFFFF);
    }

    // Bit i set = shader program i compiled and linked (for the on-device shader test).
    int programsOk() const {
        int mask = 0;
        for (int i = 0; i < 4; ++i) if (programs_[i].id != 0) mask |= 1 << i;
        return mask;
    }

private:
    struct Program {
        GLuint id = 0;
        GLint uvScale = -1;
        GLint texSize = -1;
        GLint sourceSize = -1;
        GLint outputSize = -1;
    };

    GLuint compile(GLenum type, const char* src);
    Program link(const char* fragmentSrc);
    void computeViewport(int frameW, int frameH, int& x, int& y, int& w, int& h) const;
    void upload(const Frame& frame);

    // Everything below is touched only on the GL thread...
    Program programs_[4];
    GLuint texture_ = 0;
    GLuint vao_ = 0;
    GLuint vbo_ = 0;
    int surfaceW_ = 0;
    int surfaceH_ = 0;
    int frameW_ = 256;
    int frameH_ = 224;
    GLint currentFilter_ = -1;
    // A new GL context starts with an empty texture: re-upload the last frame we showed, so
    // rotating or folding while paused doesn't leave a black screen.
    bool needsReupload_ = false;

    // ...except these, which come from the UI thread.
    std::atomic<AspectMode> aspect_{AspectMode::PixelPerfect8x7};
    std::atomic<bool> integerScale_{true};
    std::atomic<ShaderMode> shader_{ShaderMode::Pixel};
    std::atomic<int> sizePercent_{100};
    std::atomic<float> position_{0.5f};
    // Written on the GL thread, read anywhere (see lastViewport).
    std::atomic<uint64_t> viewport_{0};
};

}  // namespace den
