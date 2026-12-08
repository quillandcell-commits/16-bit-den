// 16-Bit Den - OpenGL ES 3.0 video output.
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#include "gl_renderer.h"

#include <algorithm>
#include <cmath>

#include "den_log.h"

namespace den {

namespace {
constexpr int kTexSize = 512;  // holds 512x480 (hi-res + interlace), the largest SNES frame

const char* kVertexShader = R"(#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform highp vec2 uUvScale;
out highp vec2 vUv;
void main() {
    vUv = aUv * uUvScale;
    gl_Position = vec4(aPos, 0.0, 1.0);
})";

// All fragment shaders use highp: UV and scanline math at mediump bands / shimmers on many
// Mali and Adreno GPUs. (highp is guaranteed in GLSL ES 3.00 fragment shaders.)
//   vUv         texture coords of the SNES picture inside the 512x512 texture
//   uTexSize    texture size in texels (512, 512)
//   uSourceSize SNES picture size in texels (e.g. 256x224, 512x448)
//   uOutputSize on-screen size of the picture in pixels

// 0. Pixel-perfect: nearest neighbour (texture filter GL_NEAREST).
const char* kPixelShader = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
out vec4 fragColor;
void main() {
    fragColor = vec4(texture(uTex, vUv).rgb, 1.0);
})";

// Shared helper: "sharp bilinear". Pixels stay crisp, but at non-integer scales the one
// screen pixel on each pixel border is blended, so there's no uneven pixel width or shimmer.
// Needs the texture filter GL_LINEAR.
#define SHARP_BILINEAR_FN R"(
vec3 sharpBilinear(vec2 uv) {
    vec2 texel = uv * uTexSize;
    vec2 scale = max(floor(uOutputSize / uSourceSize), vec2(1.0));
    vec2 base = floor(texel);
    vec2 centerDist = fract(texel) - 0.5;
    vec2 regionRange = 0.5 - 0.5 / scale;
    vec2 f = (centerDist - clamp(centerDist, -regionRange, regionRange)) * scale + 0.5;
    return texture(uTex, (base + f) / uTexSize).rgb;
}
)"

const char* kSharpBilinearShader = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uTexSize;
uniform vec2 uSourceSize;
uniform vec2 uOutputSize;
out vec4 fragColor;
)" SHARP_BILINEAR_FN R"(
void main() {
    fragColor = vec4(sharpBilinear(vUv), 1.0);
})";

// 2. Subtle CRT scanlines: darkens the gap between SNES lines (not the lines themselves) and
// lifts brightness slightly to make up for it. Fades out when the screen is too small to
// draw clean lines (under 3 screen pixels per SNES line).
const char* kCrtShader = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uTexSize;
uniform vec2 uSourceSize;
uniform vec2 uOutputSize;
out vec4 fragColor;
)" SHARP_BILINEAR_FN R"(
void main() {
    vec3 color = sharpBilinear(vUv);
    // Interlaced / hi-res frames (448+ lines) still get scanlines at the 224-line pitch.
    float lines = uSourceSize.y > 300.0 ? uSourceSize.y * 0.5 : uSourceSize.y;
    float linePos = fract(vUv.y * uTexSize.y * (lines / uSourceSize.y));
    float d = abs(linePos - 0.5) * 2.0;                     // 0 = middle of a line, 1 = gap
    float pixelsPerLine = uOutputSize.y / lines;
    float strength = 0.38 * smoothstep(2.0, 3.5, pixelsPerLine);
    float scan = 1.0 - strength * d * d * d;
    color *= scan * (1.0 + strength * 0.35);
    fragColor = vec4(min(color, vec3(1.0)), 1.0);
})";

// 3. LCD grid: each SNES pixel drawn as a cell with a thin darker border, like a handheld
// LCD. Border width is ~1 screen pixel whatever the zoom.
const char* kLcdShader = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uTexSize;
uniform vec2 uSourceSize;
uniform vec2 uOutputSize;
out vec4 fragColor;
void main() {
    vec2 texel = vUv * uTexSize;
    // Clamp to the active picture so the bottom/right edge never samples past the frame.
    ivec2 coord = clamp(ivec2(floor(texel)), ivec2(0), ivec2(uSourceSize) - 1);
    vec3 color = texelFetch(uTex, coord, 0).rgb;
    vec2 cell = fract(texel);
    vec2 pixelsPerCell = uOutputSize / uSourceSize;
    vec2 edge = clamp(1.0 / pixelsPerCell, 0.0, 0.5);
    vec2 inside = smoothstep(vec2(0.0), edge, cell) * smoothstep(vec2(0.0), edge, 1.0 - cell);
    float grid = mix(0.62, 1.0, inside.x * inside.y);
    float fade = smoothstep(2.0, 3.5, min(pixelsPerCell.x, pixelsPerCell.y));  // too small: no grid
    color *= mix(1.0, grid, fade) * (1.0 + 0.12 * fade);
    fragColor = vec4(min(color, vec3(1.0)), 1.0);
})";

const char* kFragmentShaders[4] = {kPixelShader, kSharpBilinearShader, kCrtShader, kLcdShader};

// x, y, u, v  (v = 0 is the top row of the SNES picture)
const float kQuad[] = {
    -1.f, -1.f, 0.f, 1.f,
     1.f, -1.f, 1.f, 1.f,
    -1.f,  1.f, 0.f, 0.f,
     1.f,  1.f, 1.f, 0.f,
};
}  // namespace

GLuint GlRenderer::compile(GLenum type, const char* src) {
    GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &src, nullptr);
    glCompileShader(shader);
    GLint ok = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[1024];
        glGetShaderInfoLog(shader, sizeof(log), nullptr, log);
        DEN_LOGE("gl: shader compile failed: %s", log);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

GlRenderer::Program GlRenderer::link(const char* fragmentSrc) {
    Program p;
    GLuint vs = compile(GL_VERTEX_SHADER, kVertexShader);
    GLuint fs = compile(GL_FRAGMENT_SHADER, fragmentSrc);
    if (!vs || !fs) {
        if (vs) glDeleteShader(vs);
        if (fs) glDeleteShader(fs);
        return p;
    }
    GLuint id = glCreateProgram();
    glAttachShader(id, vs);
    glAttachShader(id, fs);
    glLinkProgram(id);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(id, GL_LINK_STATUS, &ok);
    if (!ok) {
        char log[1024];
        glGetProgramInfoLog(id, sizeof(log), nullptr, log);
        DEN_LOGE("gl: program link failed: %s", log);
        glDeleteProgram(id);
        return p;
    }
    p.id = id;
    p.uvScale = glGetUniformLocation(id, "uUvScale");
    p.texSize = glGetUniformLocation(id, "uTexSize");
    p.sourceSize = glGetUniformLocation(id, "uSourceSize");
    p.outputSize = glGetUniformLocation(id, "uOutputSize");
    return p;
}

void GlRenderer::onSurfaceCreated() {
    // A new EGL context: every old GL object is gone, so create everything again.
    for (int i = 0; i < 4; ++i) programs_[i] = link(kFragmentShaders[i]);

    glGenTextures(1, &texture_);
    glBindTexture(GL_TEXTURE_2D, texture_);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB565, kTexSize, kTexSize, 0, GL_RGB, GL_UNSIGNED_SHORT_5_6_5, nullptr);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    currentFilter_ = GL_NEAREST;

    glGenVertexArrays(1, &vao_);
    glBindVertexArray(vao_);
    glGenBuffers(1, &vbo_);
    glBindBuffer(GL_ARRAY_BUFFER, vbo_);
    glBufferData(GL_ARRAY_BUFFER, sizeof(kQuad), kQuad, GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), nullptr);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(float), reinterpret_cast<void*>(2 * sizeof(float)));
    glBindVertexArray(0);
    needsReupload_ = true;
}

void GlRenderer::onSurfaceChanged(int width, int height) {
    surfaceW_ = width;
    surfaceH_ = height;
}

void GlRenderer::computeViewport(int frameW, int frameH, int& x, int& y, int& w, int& h) const {
    // Logical SNES resolution: hi-res (512 wide) and interlaced (448+ tall) frames are 2x.
    const double logicalW = frameW > 256 ? frameW / 2.0 : frameW;
    const double logicalH = frameH > 240 ? frameH / 2.0 : frameH;
    const double displayW = aspect_.load() == AspectMode::Crt4x3 ? logicalH * 4.0 / 3.0 : logicalW;
    const double displayH = logicalH;

    double scale = std::min(surfaceW_ / displayW, surfaceH_ / displayH);
    if (integerScale_.load() && scale >= 1.0) scale = std::floor(scale);
    w = static_cast<int>(std::lround(displayW * scale));
    h = static_cast<int>(std::lround(displayH * scale));
    x = (surfaceW_ - w) / 2;
    y = (surfaceH_ - h) / 2;
}

void GlRenderer::upload(const Frame& f) {
    if (f.width <= 0 || f.height <= 0) return;
    frameW_ = f.width;
    frameH_ = f.height;
    glPixelStorei(GL_UNPACK_ALIGNMENT, 2);
    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, f.width, f.height, GL_RGB, GL_UNSIGNED_SHORT_5_6_5, f.pixels.data());
}

void GlRenderer::draw(FrameBuffer& frames) {
    glBindTexture(GL_TEXTURE_2D, texture_);
    if (const Frame* f = frames.acquireNewest()) {
        upload(*f);
    } else if (needsReupload_) {
        upload(frames.frontFrame());  // paused: nothing new is coming, show the last frame again
    }
    needsReupload_ = false;

    glViewport(0, 0, surfaceW_, surfaceH_);
    glClearColor(0.f, 0.f, 0.f, 1.f);
    glClear(GL_COLOR_BUFFER_BIT);

    int x, y, w, h;
    computeViewport(frameW_, frameH_, x, y, w, h);
    glViewport(x, y, w, h);
    {
        // GL counts y from the bottom; report from the top like Android views do.
        const int top = surfaceH_ - (y + h);
        auto u16 = [](int v) { return static_cast<uint64_t>(v < 0 ? 0 : v > 0xFFFF ? 0xFFFF : v); };
        viewport_.store(u16(x) | (u16(top) << 16) | (u16(w) << 32) | (u16(h) << 48), std::memory_order_relaxed);
    }

    int mode = static_cast<int>(shader_.load());
    if (mode < 0 || mode > 3 || programs_[mode].id == 0) mode = 0;  // fall back to pixel
    const Program& p = programs_[mode];

    // Pixel and LCD read exact texels; Sharp Bilinear and CRT blend borders themselves.
    const GLint filter = (mode == 1 || mode == 2) ? GL_LINEAR : GL_NEAREST;
    if (filter != currentFilter_) {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        currentFilter_ = filter;
    }

    glUseProgram(p.id);
    glUniform2f(p.uvScale, float(frameW_) / kTexSize, float(frameH_) / kTexSize);
    if (p.texSize >= 0) glUniform2f(p.texSize, float(kTexSize), float(kTexSize));
    if (p.sourceSize >= 0) glUniform2f(p.sourceSize, float(frameW_), float(frameH_));
    if (p.outputSize >= 0) glUniform2f(p.outputSize, float(w), float(h));
    glBindVertexArray(vao_);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);
}

}  // namespace den
