// 16-Bit Den - JNI bridge between Kotlin (com.quillandcell.bitden.emu.NativeBridge) and the
// native frontend. Kept deliberately thin: all logic lives in frontend/ (portable, host-tested)
// and in the Kotlin EmulatorSession.
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#include <jni.h>

#include <cmath>
#include <memory>
#include <string>
#include <vector>

#include "audio_output.h"
#include "den_log.h"
#include "emu_loop.h"
#include "gl_renderer.h"
#include "libretro_host.h"

using namespace den;

namespace {
LibretroHost& host() { return LibretroHost::get(); }

EmuLoop& loop() {
    static EmuLoop instance(LibretroHost::get());
    return instance;
}

AudioOutput& audioOut() {
    static AudioOutput instance(LibretroHost::get().audio());
    return instance;
}

GlRenderer& renderer() {
    static GlRenderer instance;
    return instance;
}

std::string toString(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars ? chars : "");
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

jstring errorOrNull(JNIEnv* env, bool ok, const std::string& error) {
    return ok ? nullptr : env->NewStringUTF(error.c_str());
}
}  // namespace

#define DEN_JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_quillandcell_bitden_emu_NativeBridge_##name

// ---------------------------------------------------------------- core & game lifecycle ----
DEN_JNI(jstring, nativeInit)(JNIEnv* env, jobject, jstring coreLibrary, jstring systemDir, jstring saveDir) {
    host().setDirectories(toString(env, systemDir), toString(env, saveDir));
    std::string error;
    bool ok = host().openCore(toString(env, coreLibrary), error);
    if (!ok) DEN_LOGE("init: %s", error.c_str());
    return errorOrNull(env, ok, error);
}

DEN_JNI(jstring, nativeLoadGame)(JNIEnv* env, jobject, jstring romPath) {
    std::string path = toString(env, romPath);
    std::string error;
    bool ok = false;
    loop().runAndWait([&] { ok = host().loadGame(path, error); });
    loop().clearRewindHistory();
    return errorOrNull(env, ok, error);
}

DEN_JNI(void, nativeUnloadGame)(JNIEnv*, jobject) {
    loop().runAndWait([] { host().unloadGame(); });
}

// Starts the emulation thread and the audio stream.
DEN_JNI(void, nativeStart)(JNIEnv*, jobject) {
    // The loop asks the stream before every frame whether it is really playing, and switches
    // to timer pacing if it isn't (e.g. the stream died and couldn't be reopened).
    loop().setAudioActiveProbe([] { return audioOut().active(); });
    loop().setAudioDriven(true);
    loop().setPaused(false);
    loop().start();
    audioOut().start(static_cast<int>(std::lround(host().sampleRate())));
}

DEN_JNI(void, nativeStop)(JNIEnv*, jobject) {
    audioOut().stop();
    loop().setAudioDriven(false);
    loop().stop();
}

// Pausing also writes battery saves (.srm) so nothing is lost if Android kills the app.
DEN_JNI(void, nativeSetPaused)(JNIEnv*, jobject, jboolean paused) {
    loop().setPaused(paused);
    audioOut().setPaused(paused);
    if (paused) loop().runAndWait([] { host().flushSram(); });
}

DEN_JNI(void, nativeReset)(JNIEnv*, jobject) {
    loop().run([] { host().reset(); });
}

DEN_JNI(jboolean, nativeFlushSram)(JNIEnv*, jobject) {
    bool ok = false;
    loop().runAndWait([&] { ok = host().flushSram(); });
    return ok;
}

DEN_JNI(void, nativeSetSpeed)(JNIEnv*, jobject, jint multiplier) {
    loop().setSpeedMultiplier(multiplier);
}

DEN_JNI(void, nativeSetOption)(JNIEnv* env, jobject, jstring key, jstring value) {
    host().setOption(toString(env, key), toString(env, value));
}

DEN_JNI(jdouble, nativeFps)(JNIEnv*, jobject) { return host().fps(); }
DEN_JNI(jdouble, nativeSampleRate)(JNIEnv*, jobject) { return host().sampleRate(); }
DEN_JNI(jlong, nativeFramesRun)(JNIEnv*, jobject) { return static_cast<jlong>(host().framesRun()); }

// ---------------------------------------------------------------- save states & cheats ----
DEN_JNI(jstring, nativeSaveState)(JNIEnv* env, jobject, jstring path) {
    std::string p = toString(env, path), error;
    bool ok = false;
    loop().runAndWait([&] { ok = host().saveStateFile(p, error); });
    return errorOrNull(env, ok, error);
}

DEN_JNI(jstring, nativeLoadState)(JNIEnv* env, jobject, jstring path) {
    std::string p = toString(env, path), error;
    bool ok = false;
    loop().runAndWait([&] { ok = host().loadStateFile(p, error); });
    if (ok) loop().clearRewindHistory();  // history before the load belongs to another timeline
    return errorOrNull(env, ok, error);
}

// Last picture as [width, height, ARGB pixels...], or null if there's none yet.
DEN_JNI(jintArray, nativeCaptureFrame)(JNIEnv* env, jobject) {
    std::vector<uint16_t> pixels;
    int w = 0, h = 0;
    bool ok = false;
    loop().runAndWait([&] { ok = host().copyLastFrame(pixels, w, h); });
    if (!ok) return nullptr;
    const size_t n = static_cast<size_t>(w) * h;
    std::vector<jint> out(n + 2);
    out[0] = w;
    out[1] = h;
    for (size_t i = 0; i < n; ++i) {
        const uint16_t p = pixels[i];
        const uint32_t r = (p >> 11) & 0x1F, g = (p >> 5) & 0x3F, b = p & 0x1F;
        out[i + 2] = static_cast<jint>(0xFF000000u | (((r << 3) | (r >> 2)) << 16) | (((g << 2) | (g >> 4)) << 8) | ((b << 3) | (b >> 2)));
    }
    jintArray arr = env->NewIntArray(static_cast<jsize>(out.size()));
    env->SetIntArrayRegion(arr, 0, static_cast<jsize>(out.size()), out.data());
    return arr;
}

// Codes must already be validated and normalised by Kotlin (CheatCodes): one code per call.
DEN_JNI(void, nativeSetCheats)(JNIEnv* env, jobject, jobjectArray codes) {
    std::vector<std::string> list;
    const jsize n = codes ? env->GetArrayLength(codes) : 0;
    for (jsize i = 0; i < n; ++i) {
        auto s = static_cast<jstring>(env->GetObjectArrayElement(codes, i));
        list.push_back(toString(env, s));
        env->DeleteLocalRef(s);
    }
    loop().runAndWait([&] {
        host().cheatReset();
        for (size_t i = 0; i < list.size(); ++i) host().cheatSet(static_cast<unsigned>(i), true, list[i]);
    });
}

// ------------------------------------------------------------------------------- rewind ----
DEN_JNI(void, nativeSetRewinding)(JNIEnv*, jobject, jboolean held) { loop().setRewindHeld(held); }
DEN_JNI(void, nativeSetRewindEnabled)(JNIEnv*, jobject, jboolean enabled) { loop().setRewindEnabled(enabled); }
DEN_JNI(void, nativeSetRewindConfig)(JNIEnv*, jobject, jint budgetMb, jint snapshotInterval) {
    loop().setRewindConfig(static_cast<size_t>(budgetMb) * 1024u * 1024u, snapshotInterval);
}
DEN_JNI(jdouble, nativeRewindSeconds)(JNIEnv*, jobject) { return loop().rewindSecondsAvailable(); }
DEN_JNI(jint, nativeRewindCaptureMicros)(JNIEnv*, jobject) { return loop().rewindCaptureMicros(); }

// -------------------------------------------------------------------------------- input ----
DEN_JNI(void, nativeSetButtons)(JNIEnv*, jobject, jint port, jint mask) {
    host().setButtons(port, static_cast<uint32_t>(mask));
}

DEN_JNI(void, nativeSetTurbo)(JNIEnv*, jobject, jint mask) {
    host().setTurbo(static_cast<uint32_t>(mask));
}

DEN_JNI(void, nativeSetPortDevice)(JNIEnv*, jobject, jint port, jint device) {
    host().setPortDevice(port, static_cast<unsigned>(device));
}

DEN_JNI(void, nativeSetPointer)(JNIEnv*, jobject, jint x, jint y, jboolean down, jint buttons) {
    host().setPointer(x, y, down == JNI_TRUE, static_cast<uint32_t>(buttons));
}

DEN_JNI(void, nativeAddMouseMotion)(JNIEnv*, jobject, jint dx, jint dy) {
    host().addMouseMotion(dx, dy);
}

DEN_JNI(void, nativeSetMouseButtons)(JNIEnv*, jobject, jint buttons) {
    host().setMouseButtons(static_cast<uint32_t>(buttons));
}

DEN_JNI(jintArray, nativeViewport)(JNIEnv* env, jobject) {
    int v[4];
    renderer().lastViewport(v);
    jintArray out = env->NewIntArray(4);
    if (out) env->SetIntArrayRegion(out, 0, 4, v);
    return out;
}

// -------------------------------------------------------------------- video (GL thread) ----
DEN_JNI(void, nativeSurfaceCreated)(JNIEnv*, jobject) { renderer().onSurfaceCreated(); }
DEN_JNI(void, nativeSurfaceChanged)(JNIEnv*, jobject, jint w, jint h) { renderer().onSurfaceChanged(w, h); }
DEN_JNI(void, nativeDrawFrame)(JNIEnv*, jobject) { renderer().draw(host().frames()); }

DEN_JNI(void, nativeSetAspectMode)(JNIEnv*, jobject, jint mode) {
    renderer().setAspectMode(mode == 2 ? AspectMode::Stretch : mode == 1 ? AspectMode::Crt4x3 : AspectMode::PixelPerfect8x7);
}

DEN_JNI(void, nativeSetPicturePlacement)(JNIEnv*, jobject, jint sizePercent, jfloat position) {
    renderer().setPicturePlacement(sizePercent, position);
}

// ------------------------------------------------------------------------------ audio ----
DEN_JNI(void, nativeSetVolume)(JNIEnv*, jobject, jint percent) { audioOut().setVolume(percent); }

// Bluetooth headphones: more sound buffered in Oboe and in the ring (pacing target).
DEN_JNI(void, nativeSetLargeAudioBuffer)(JNIEnv*, jobject, jboolean large) {
    audioOut().setLargeBuffer(large);
    loop().setTargetAudioMs(large ? 128 : 64);
}

DEN_JNI(void, nativeSetIntegerScale)(JNIEnv*, jobject, jboolean on) { renderer().setIntegerScale(on); }

DEN_JNI(void, nativeSetShader)(JNIEnv*, jobject, jint shader) { renderer().setShader(static_cast<ShaderMode>(shader)); }

// ------------------------------------------------------------------ test-only helpers ----
// Used by the instrumented boot test. They run frames synchronously and must only be called
// while the emulation thread is stopped.
DEN_JNI(void, nativeRunFramesForTest)(JNIEnv*, jobject, jint count) {
    for (int i = 0; i < count; ++i) host().runFrame();
}

// Returns [width, height, distinctColors, hashLow32] of the newest frame.
DEN_JNI(jintArray, nativeLatestFrameInfoForTest)(JNIEnv* env, jobject) {
    FrameBuffer& fb = host().frames();
    fb.acquireNewest();
    const Frame& f = fb.frontFrame();
    std::vector<bool> seen(65536, false);
    int colors = 0;
    uint32_t hash = 2166136261u;
    for (int i = 0; i < f.width * f.height; ++i) {
        const uint16_t p = f.pixels[i];
        if (!seen[p]) { seen[p] = true; ++colors; }
        hash = (hash ^ p) * 16777619u;
    }
    jint values[4] = {f.width, f.height, colors, static_cast<jint>(hash)};
    jintArray out = env->NewIntArray(4);
    env->SetIntArrayRegion(out, 0, 4, values);
    return out;
}

// Needs a current GLES 3 context (the test makes an off-screen one). Compiles every shader,
// draws a test frame with each, and returns [programsOkMask, glErrorAfterDrawing].
DEN_JNI(jintArray, nativeCompileShadersForTest)(JNIEnv* env, jobject) {
    GlRenderer r;
    r.onSurfaceCreated();
    r.onSurfaceChanged(512, 448);
    FrameBuffer fb;
    Frame& f = fb.backFrame();
    f.width = 256;
    f.height = 224;
    for (int i = 0; i < 256 * 224; ++i) f.pixels[i] = static_cast<uint16_t>(i * 2654435761u >> 16);
    fb.publish();
    GLenum error = GL_NO_ERROR;
    for (int mode = 0; mode < 4; ++mode) {
        r.setShader(static_cast<ShaderMode>(mode));
        r.draw(fb);
        GLenum e = glGetError();
        if (e != GL_NO_ERROR && error == GL_NO_ERROR) error = e;
    }
    jint values[2] = {r.programsOk(), static_cast<jint>(error)};
    jintArray out = env->NewIntArray(2);
    env->SetIntArrayRegion(out, 0, 2, values);
    return out;
}

// Drains the audio ring and returns [frames, rms].
DEN_JNI(jdoubleArray, nativeDrainAudioForTest)(JNIEnv* env, jobject) {
    AudioRing& ring = host().audio();
    std::vector<int16_t> buf(4096 * 2);
    double frames = 0, sumSq = 0;
    for (;;) {
        size_t n = ring.read(buf.data(), 4096);
        for (size_t i = 0; i < n * 2; ++i) sumSq += double(buf[i]) * buf[i];
        frames += double(n);
        if (n < 4096) break;
    }
    jdouble values[2] = {frames, frames > 0 ? std::sqrt(sumSq / (frames * 2)) : 0.0};
    jdoubleArray out = env->NewDoubleArray(2);
    env->SetDoubleArrayRegion(out, 0, 2, values);
    return out;
}
