// 16-Bit Den - host tests for the native frontend + bsnes core.
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// Usage: den_host_tests <path/to/libbsnes_libretro.so> <path/to/den_test_pattern.sfc> <scratch dir>
#include <sys/stat.h>

#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <functional>
#include <string>
#include <thread>
#include <vector>
#include <algorithm>

#include "audio_gain.h"
#include "audio_ring.h"
#include "emu_loop.h"
#include "frame_buffer.h"
#include "libretro_host.h"
#include "picture_rect.h"
#include "rewind_buffer.h"

using namespace den;

namespace {
int g_failures = 0;
int g_checks = 0;

#define CHECK(cond, ...)                                                    \
    do {                                                                    \
        ++g_checks;                                                         \
        if (!(cond)) {                                                      \
            ++g_failures;                                                   \
            std::fprintf(stderr, "  FAIL %s:%d: %s -- ", __FILE__, __LINE__, #cond); \
            std::fprintf(stderr, __VA_ARGS__);                              \
            std::fprintf(stderr, "\n");                                     \
        }                                                                   \
    } while (0)

void runTest(const char* name, const std::function<void()>& fn) {
    const int before = g_failures;
    std::fprintf(stderr, "[ RUN  ] %s\n", name);
    fn();
    std::fprintf(stderr, "[ %s ] %s\n", g_failures == before ? " OK " : "FAIL", name);
}

uint64_t frameHash(const Frame& f) {
    uint64_t h = 1469598103934665603ull;  // FNV-1a
    for (int i = 0; i < f.width * f.height; ++i) {
        h ^= f.pixels[i];
        h *= 1099511628211ull;
    }
    return h;
}

double fractionOf(const Frame& f, uint16_t color) {
    int n = 0;
    for (int i = 0; i < f.width * f.height; ++i) n += f.pixels[i] == color;
    return (f.width * f.height) != 0 ? double(n) / (f.width * f.height) : 0.0;
}

int distinctColors(const Frame& f) {
    std::vector<bool> seen(65536, false);
    int n = 0;
    for (int i = 0; i < f.width * f.height; ++i) {
        if (!seen[f.pixels[i]]) { seen[f.pixels[i]] = true; ++n; }
    }
    return n;
}

struct AudioStats { size_t frames; double rms; int zeroCrossings; };

AudioStats drainAudio(AudioRing& ring) {
    std::vector<int16_t> buf(4096 * 2);
    AudioStats s{0, 0.0, 0};
    double sumSq = 0;
    int16_t prev = 0;
    for (;;) {
        size_t n = ring.read(buf.data(), 4096);
        for (size_t i = 0; i < n; ++i) {
            const int16_t l = buf[i * 2];
            sumSq += double(l) * l;
            if ((prev < 0 && l >= 0) || (prev >= 0 && l < 0)) ++s.zeroCrossings;
            prev = l;
        }
        s.frames += n;
        if (n < 4096) break;
    }
    s.rms = s.frames ? std::sqrt(sumSq / s.frames) : 0.0;
    return s;
}

const Frame* runFrames(LibretroHost& host, int n) {
    const Frame* latest = nullptr;
    for (int i = 0; i < n; ++i) {
        host.runFrame();
        if (const Frame* f = host.frames().acquireNewest()) latest = f;
    }
    return latest ? latest : &host.frames().frontFrame();
}

bool readFile(const std::string& path, std::vector<uint8_t>& out) {
    std::ifstream in(path, std::ios::binary);
    if (!in) return false;
    out.assign(std::istreambuf_iterator<char>(in), {});
    return true;
}
}  // namespace

int main(int argc, char** argv) {
    if (argc < 4) {
        std::fprintf(stderr, "usage: %s <core.so> <test.sfc> <scratch dir>\n", argv[0]);
        return 2;
    }
    const std::string corePath = argv[1];
    const std::string romPath = argv[2];
    const std::string scratch = argv[3];
    const std::string saveDir = scratch + "/saves";
    mkdir(scratch.c_str(), 0755);
    mkdir(saveDir.c_str(), 0755);
    std::remove((saveDir + "/den_test_pattern.srm").c_str());

    // ---------------- pure data-structure tests ---------------------------------------------
    runTest("Picture placement: aspect, integer scale, stretch, size and position", [] {
        // Landscape 2400x1080, 256x224 frame, 8:7, integer: scale floor(1080/224)=4 -> 1024x896, centred.
        PictureRect r = computePictureRect(2400, 1080, 256, 224, AspectMode::PixelPerfect8x7, true, 100, 0.5f);
        CHECK(r.w == 1024 && r.h == 896, "8:7 integer %dx%d", r.w, r.h);
        CHECK(r.x == 688 && r.top == 92, "centred at %d,%d", r.x, r.top);
        // Same, against the top and the bottom.
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::PixelPerfect8x7, true, 100, 0.f).top == 0, "top");
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::PixelPerfect8x7, true, 100, 1.f).top == 184, "bottom");
        // 4:3 without integer scaling fills the height.
        r = computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 100, 0.5f);
        CHECK(r.h == 1080 && r.w == 1440, "4:3 %dx%d", r.w, r.h);
        // Stretch: whole screen in landscape, integer scaling ignored.
        r = computePictureRect(2400, 1080, 256, 224, AspectMode::Stretch, true, 100, 0.5f);
        CHECK(r.x == 0 && r.top == 0 && r.w == 2400 && r.h == 1080, "stretch landscape %d,%d %dx%d", r.x, r.top, r.w, r.h);
        // Stretch in portrait: full width, 4:3 tall, at the top by default.
        r = computePictureRect(1080, 2400, 256, 224, AspectMode::Stretch, false, 100, 0.f);
        CHECK(r.w == 1080 && r.h == 810 && r.top == 0, "stretch portrait %dx%d top %d", r.w, r.h, r.top);
        // Portrait 8:7 at the top: same picture the old fixed-size portrait box gave.
        r = computePictureRect(1080, 2400, 256, 224, AspectMode::PixelPerfect8x7, false, 100, 0.f);
        CHECK(r.w == 1080 && r.h == 945 && r.top == 0, "portrait 8:7 %dx%d", r.w, r.h);
        // Size 50 % (and out-of-range values clamp).
        r = computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 50, 0.5f);
        CHECK(r.h == 540, "50%% height %d", r.h);
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 10, 0.5f).h == 540, "size clamps at 50");
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 100, 7.f).top == 0, "full height: no free space");
        // Hi-res 512x448 frames count as 256x224.
        r = computePictureRect(2400, 1080, 512, 448, AspectMode::PixelPerfect8x7, true, 100, 0.5f);
        CHECK(r.w == 1024 && r.h == 896, "hi-res %dx%d", r.w, r.h);
        CHECK(computePictureRect(0, 0, 256, 224, AspectMode::Crt4x3, false, 100, 0.5f).w == 0, "no surface yet");
    });

    runTest("Game volume: squared curve, mute, full volume untouched", [] {
        CHECK(volumeToGainQ15(100) == 32768 && volumeToGainQ15(0) == 0, "ends");
        CHECK(volumeToGainQ15(50) == 8192, "50%% -> quarter gain, got %d", volumeToGainQ15(50));
        CHECK(volumeToGainQ15(150) == 32768 && volumeToGainQ15(-3) == 0, "clamped");
        int16_t s[4] = {1000, -1000, 32767, -32768};
        applyGainQ15(s, 4, 32768);
        CHECK(s[0] == 1000 && s[3] == -32768, "100%% must not change samples");
        applyGainQ15(s, 4, 16384);
        CHECK(s[0] == 500 && s[1] == -500 && s[2] == 16383 && s[3] == -16384, "half gain %d %d %d %d", s[0], s[1], s[2], s[3]);
        applyGainQ15(s, 4, 0);
        CHECK(s[0] == 0 && s[2] == 0, "mute");
    });

    runTest("AudioRing keeps order, pads underruns with silence, drops overflow", [] {
        AudioRing ring(8);
        CHECK(ring.capacityFrames() == 8, "capacity %zu", ring.capacityFrames());
        int16_t in[20];
        for (int i = 0; i < 20; ++i) in[i] = int16_t(i + 1);
        CHECK(ring.write(in, 10) == 8, "should accept only 8 frames");
        CHECK(ring.droppedFrames() == 2, "dropped %llu", (unsigned long long)ring.droppedFrames());
        int16_t out[24] = {};
        CHECK(ring.read(out, 12) == 8, "should read 8");
        CHECK(out[0] == 1 && out[1] == 2 && out[15] == 16, "order broken");
        CHECK(out[16] == 0 && out[23] == 0, "underrun not silent");
        CHECK(ring.underrunFrames() == 4, "underrun count");
    });

    runTest("FrameBuffer hands the newest frame to the reader exactly once", [] {
        FrameBuffer fb;
        CHECK(fb.acquireNewest() == nullptr, "nothing published yet");
        fb.backFrame().width = 1; fb.publish();
        fb.backFrame().width = 2; fb.publish();
        const Frame* f = fb.acquireNewest();
        CHECK(f && f->width == 2 && f->serial == 2, "expected newest frame");
        CHECK(fb.acquireNewest() == nullptr, "same frame returned twice");
        fb.backFrame().width = 3; fb.publish();
        f = fb.acquireNewest();
        CHECK(f && f->width == 3, "third frame");
    });

    runTest("FrameBuffer::newestPublished finds the last published frame from the writer side", [] {
        FrameBuffer fb;
        CHECK(fb.newestPublished() == nullptr, "nothing published yet");
        fb.backFrame().width = 7; fb.publish();
        CHECK(fb.newestPublished() && fb.newestPublished()->width == 7, "first frame");
        fb.backFrame().width = 8; fb.publish();
        (void)fb.acquireNewest();                // the reader takes frame 8 to the front
        fb.backFrame().width = 9;                // being drawn, not yet published
        CHECK(fb.newestPublished() && fb.newestPublished()->width == 8, "must not return the unpublished back frame");
        fb.publish();
        CHECK(fb.newestPublished() && fb.newestPublished()->width == 9, "after publishing 9");
    });

    runTest("Turbo: held turbo buttons alternate 2 frames on / 2 frames off; others stay held", [] {
        const uint32_t held = kPadB | kPadA, turbo = kPadB;
        int on = 0;
        for (uint64_t f = 0; f < 8; ++f) {
            uint32_t m = LibretroHost::applyTurbo(held, turbo, f);
            CHECK(m & kPadA, "non-turbo A released on frame %llu", (unsigned long long)f);
            if (m & kPadB) ++on;
        }
        CHECK(on == 4, "B pressed on %d of 8 frames", on);
        CHECK(LibretroHost::applyTurbo(held, turbo, 0) & kPadB, "frames 0-1 pressed");
        CHECK(!(LibretroHost::applyTurbo(held, turbo, 2) & kPadB), "frames 2-3 released");
        CHECK(LibretroHost::applyTurbo(0, turbo, 0) == 0, "nothing held, nothing pressed");
    });

    runTest("RewindBuffer steps back through exact past states, within its byte budget", [] {
        const size_t kSize = 300000;
        std::vector<std::vector<uint8_t>> history;
        std::vector<uint8_t> state(kSize, 0);
        RewindBuffer rb(64 * 1024);
        uint32_t seed = 12345;
        for (int i = 0; i < 200; ++i) {
            for (int k = 0; k < 500; ++k) {  // a few hundred bytes change per "frame"
                seed = seed * 1664525u + 1013904223u;
                state[seed % kSize] = uint8_t(seed >> 24);
            }
            history.push_back(state);
            rb.push(state.data(), state.size());
        }
        CHECK(rb.bytesUsed() <= rb.byteBudget(), "over budget: %zu", rb.bytesUsed());
        const size_t kept = rb.snapshotsAvailable();
        std::fprintf(stderr, "       64 KB budget keeps %zu of 199 deltas (%.0f bytes each)\n", kept, double(rb.bytesUsed()) / kept);
        CHECK(kept > 0 && kept < 199, "eviction didn't happen (%zu)", kept);
        bool exact = true;
        for (size_t step = 1; step <= kept; ++step) {
            const uint8_t* p = nullptr; size_t n = 0;
            if (!rb.stepBack(p, n) || n != kSize || std::memcmp(p, history[history.size() - 1 - step].data(), kSize) != 0) {
                exact = false; break;
            }
        }
        CHECK(exact, "a rewound state differs from the original");
        const uint8_t* p = nullptr; size_t n = 0;
        CHECK(!rb.stepBack(p, n), "stepped past the oldest snapshot");
    });

    // ---------------- core + frontend ------------------------------------------------------
    LibretroHost& host = LibretroHost::get();
    host.setDirectories(scratch, saveDir);
    std::string error;
    bool opened = host.openCore(corePath, error);
    runTest("bsnes core opens through dlopen", [&] {
        CHECK(opened, "%s", error.c_str());
    });
    if (!opened) return 1;

    bool loaded = host.loadGame(romPath, error);
    runTest("homebrew test ROM loads", [&] {
        CHECK(loaded, "%s", error.c_str());
        CHECK(std::fabs(host.fps() - 60.0988) < 0.01, "fps %.4f (expected NTSC)", host.fps());
        CHECK(host.sampleRate() > 30000, "sample rate %.0f", host.sampleRate());
    });
    if (!loaded) return 1;

    runTest("VIDEO: boots, draws the checkerboard, frames change", [&] {
        const Frame* f = runFrames(host, 120);
        CHECK(f->width >= 256 && f->height >= 224, "frame %dx%d", f->width, f->height);
        std::fprintf(stderr, "       frame size %dx%d, %d colors\n", f->width, f->height, distinctColors(*f));
        CHECK(distinctColors(*f) >= 4, "only %d colors: picture is blank", distinctColors(*f));
        const uint64_t h1 = frameHash(*f);
        const Frame* f2 = runFrames(host, 1);
        CHECK(frameHash(*f2) != h1, "consecutive frames identical: game not running");
        CHECK(host.framesRun() == 121, "framesRun %llu", (unsigned long long)host.framesRun());
    });

    runTest("AUDIO: the SPC700 program plays a ~1 kHz square tone", [&] {
        drainAudio(host.audio());
        // One second of emulation, draining like the real audio thread would.
        AudioStats s{0, 0.0, 0};
        double sumSq = 0;
        for (int i = 0; i < 60; ++i) {
            runFrames(host, 1);
            AudioStats part = drainAudio(host.audio());
            s.frames += part.frames;
            s.zeroCrossings += part.zeroCrossings;
            sumSq += part.rms * part.rms * double(part.frames);
        }
        s.rms = s.frames ? std::sqrt(sumSq / double(s.frames)) : 0.0;
        const double expected = host.sampleRate() * 60.0 / host.fps();
        std::fprintf(stderr, "       %zu frames, rms %.0f, %d zero crossings\n", s.frames, s.rms, s.zeroCrossings);
        CHECK(std::fabs(double(s.frames) - expected) < expected * 0.05, "got %zu audio frames, expected ~%.0f", s.frames, expected);
        CHECK(s.rms > 1000.0, "rms %.1f: silent", s.rms);
        CHECK(s.zeroCrossings > 1500 && s.zeroCrossings < 2500, "%d crossings (expect ~2000 for 1 kHz)", s.zeroCrossings);
    });

    runTest("INPUT: holding B turns the backdrop red", [&] {
        const uint16_t red565 = 0xF800;
        CHECK(fractionOf(*runFrames(host, 2), red565) < 0.01, "red before pressing B");
        host.setButtons(0, kPadB);
        double redFraction = fractionOf(*runFrames(host, 3), red565);
        CHECK(redFraction > 0.15, "only %.2f red while B held", redFraction);
        host.setButtons(0, 0);
        CHECK(fractionOf(*runFrames(host, 3), red565) < 0.01, "still red after release");

        // Turbo on B: holding it flickers red on and off instead of staying red.
        host.setTurbo(kPadB);
        host.setButtons(0, kPadB);
        int redFrames = 0, plainFrames = 0;
        for (int i = 0; i < 16; ++i) (fractionOf(*runFrames(host, 1), red565) > 0.15 ? redFrames : plainFrames)++;
        host.setButtons(0, 0);
        host.setTurbo(0);
        runFrames(host, 3);
        CHECK(redFrames >= 4 && plainFrames >= 4, "turbo B: %d red / %d plain frames", redFrames, plainFrames);
    });

    runTest("SAVE: battery RAM is flushed to <game>.srm on demand", [&] {
        CHECK(host.flushSram(), "flushSram unsupported");
        std::vector<uint8_t> srm;
        CHECK(readFile(saveDir + "/den_test_pattern.srm", srm), "no .srm written in %s", saveDir.c_str());
        CHECK(srm.size() == 2048, "srm size %zu (header says 2 KB)", srm.size());
        CHECK(srm.size() >= 4 && std::memcmp(srm.data(), "DEN!", 4) == 0, "signature missing");
    });

    runTest("STATE: save state round-trips deterministically (rewind foundation)", [&] {
        std::vector<uint8_t> state;
        CHECK(host.serialize(state), "serialize failed");
        std::fprintf(stderr, "       state size %zu bytes\n", state.size());
        const uint64_t a = frameHash(*runFrames(host, 30));
        CHECK(host.unserialize(state.data(), state.size()), "unserialize failed");
        const uint64_t b = frameHash(*runFrames(host, 30));
        CHECK(a == b, "replay after loading state diverged");
    });

    runTest("EmuLoop: timer pacing runs at ~60 fps and accepts posted tasks", [&] {
        EmuLoop loop(host);
        const uint64_t start = host.framesRun();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1000));
        bool taskRan = false;
        loop.runAndWait([&] { taskRan = true; });
        loop.setPaused(true);
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
        const uint64_t ran = host.framesRun() - start;
        std::this_thread::sleep_for(std::chrono::milliseconds(200));
        CHECK(host.framesRun() - start == ran, "frames advanced while paused");
        loop.stop();
        std::fprintf(stderr, "       %llu frames in ~1.1 s\n", (unsigned long long)ran);
        CHECK(taskRan, "posted task never ran");
        CHECK(ran >= 55 && ran <= 75, "ran %llu frames", (unsigned long long)ran);
    });

    runTest("EmuLoop: audio pacing tracks a real-time audio consumer", [&] {
        host.audio().clear();  // as after loading a game: no stale backlog
        EmuLoop loop(host);
        loop.setAudioDriven(true);
        loop.setAudioActiveProbe([] { return true; });
        std::atomic<bool> draining{true};
        std::thread consumer([&] {  // stands in for the Oboe callback: 48 kHz in 10 ms bursts
            std::vector<int16_t> buf(480 * 2);
            auto next = std::chrono::steady_clock::now();
            while (draining.load()) {
                host.audio().read(buf.data(), 480);
                next += std::chrono::milliseconds(10);
                std::this_thread::sleep_until(next);
            }
        });
        const uint64_t start = host.framesRun();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(2000));
        const uint64_t ran = host.framesRun() - start;
        const bool stalled = loop.audioStalled();
        loop.stop();
        draining.store(false);
        consumer.join();
        std::fprintf(stderr, "       %llu frames in 2 s (audio-paced)\n", (unsigned long long)ran);
        CHECK(!stalled, "loop thinks audio stalled while it was draining");
        CHECK(ran >= 112 && ran <= 132, "ran %llu frames (expected ~120)", (unsigned long long)ran);
    });

    runTest("EmuLoop: falls back to timer pacing when audio stops draining or dies", [&] {
        host.audio().clear();
        // 1) Stream reports active but nobody reads the ring (stalled output).
        EmuLoop loop(host);
        loop.setAudioDriven(true);
        loop.setAudioActiveProbe([] { return true; });
        uint64_t start = host.framesRun();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1500));
        uint64_t ran = host.framesRun() - start;
        CHECK(loop.audioStalled(), "stall not detected");
        loop.stop();
        std::fprintf(stderr, "       stalled output: %llu frames in 1.5 s\n", (unsigned long long)ran);
        CHECK(ran >= 80 && ran <= 100, "ran %llu frames (expected ~90, not ~20)", (unsigned long long)ran);

        // 2) Stream died and couldn't reopen: probe says inactive -> straight to timer pacing.
        host.audio().clear();
        EmuLoop loop2(host);
        loop2.setAudioDriven(true);
        loop2.setAudioActiveProbe([] { return false; });
        start = host.framesRun();
        loop2.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1000));
        ran = host.framesRun() - start;
        loop2.stop();
        std::fprintf(stderr, "       dead stream: %llu frames in 1 s\n", (unsigned long long)ran);
        CHECK(ran >= 55 && ran <= 66, "ran %llu frames", (unsigned long long)ran);
    });

    runTest("REWIND: real bsnes states replay identically after stepping back", [&] {
        RewindBuffer rb;
        std::vector<uint8_t> st;
        std::vector<std::vector<uint16_t>> picAfter;  // picture one frame after each capture
        std::vector<int> micros;
        for (int i = 0; i < 60; ++i) {
            auto t0 = std::chrono::steady_clock::now();
            CHECK(host.serialize(st), "serialize");
            rb.push(st.data(), st.size());
            micros.push_back(int(std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - t0).count()));
            const Frame* f = runFrames(host, 1);
            picAfter.emplace_back(f->pixels.begin(), f->pixels.begin() + f->width * f->height);
            runFrames(host, 1);  // capture every 2nd frame, like the app
        }
        long sum = 0; for (int m : micros) sum += m;
        std::fprintf(stderr, "       capture %ld us avg (serialize+XOR+LZ4), %zu bytes for %zu deltas\n",
                     sum / long(micros.size()), rb.bytesUsed(), rb.snapshotsAvailable());
        CHECK(sum / long(micros.size()) < 4000, "capture too slow");
        // bsnes saves states at a sync point near the end of a frame, so the first frame after
        // loading one can differ in its very last scanline. Everything else must match.
        int worstRows = 0;
        bool ok = true;
        for (int back = 1; back <= 59; ++back) {
            const uint8_t* p = nullptr; size_t n = 0;
            if (!rb.stepBack(p, n) || !host.unserialize(p, n)) { ok = false; break; }
            const Frame* f = runFrames(host, 1);
            const auto& want = picAfter[59 - back];
            int rows = 0;
            for (int y = 0; y < f->height; ++y)
                if (std::memcmp(&f->pixels[y * f->width], &want[y * f->width], f->width * 2) != 0) ++rows;
            worstRows = std::max(worstRows, rows);
        }
        std::fprintf(stderr, "       worst rewound frame differs in %d of 224 rows\n", worstRows);
        CHECK(ok, "stepping back failed");
        CHECK(worstRows <= 2, "rewound picture doesn't match the original timeline (%d rows)", worstRows);
    });

    runTest("REWIND: EmuLoop records history, and holding rewind walks back in time", [&] {
        EmuLoop loop(host);
        loop.clearRewindHistory();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1500));
        const double before = loop.rewindSecondsAvailable();
        loop.setRewindHeld(true);
        std::this_thread::sleep_for(std::chrono::milliseconds(500));
        const double during = loop.rewindSecondsAvailable();
        loop.setRewindHeld(false);
        std::this_thread::sleep_for(std::chrono::milliseconds(300));
        const double after = loop.rewindSecondsAvailable();
        const int capture = loop.rewindCaptureMicros();
        loop.stop();
        std::fprintf(stderr, "       history %.2f s -> %.2f s while rewinding -> %.2f s after; capture ~%d us\n", before, during, after, capture);
        CHECK(before > 1.2 && before < 1.7, "history %.2f s after 1.5 s of play", before);
        CHECK(during < before - 0.6, "rewind didn't consume history (%.2f -> %.2f)", before, during);
        CHECK(after > during, "recording didn't resume after release");
    });

    runTest("SAVE GUARD: rewinding never overwrites a newer battery save on disk", [&] {
        const std::string srm = saveDir + "/den_test_pattern.srm";
        auto diskByte4 = [&]() -> int { std::vector<uint8_t> b; return readFile(srm, b) && b.size() > 4 ? b[4] : -1; };
        auto memByte4 = [&]() -> int { auto v = host.sramSnapshot(); return v.size() > 4 ? v[4] : -1; };
        auto pressA = [&] { host.setButtons(0, kPadA); runFrames(host, 2); host.setButtons(0, 0); runFrames(host, 2); };

        CHECK(host.sramSnapshot().size() == 2048, "SRAM regions: %zu bytes", host.sramSnapshot().size());
        RewindBuffer rb;
        std::vector<uint8_t> st;
        auto playAndRecord = [&](int frames) {
            for (int i = 0; i < frames; ++i) { runFrames(host, 1); if (i % 2 == 0 && host.serialize(st)) rb.push(st.data(), st.size()); }
        };
        auto rewind = [&](int steps) {
            host.beginRewind();
            for (int i = 0; i < steps; ++i) { const uint8_t* p; size_t n; if (rb.stepBack(p, n)) { host.unserialize(p, n); runFrames(host, 1); } }
            host.endRewind();
        };

        playAndRecord(40);
        const int oldByte = memByte4();
        pressA();                       // the "in-game save"
        const int saved = memByte4();
        CHECK(saved != oldByte, "pressing A didn't change SRAM (%d)", saved);
        playAndRecord(40);
        rewind(40);                     // back to before the save
        CHECK(memByte4() == oldByte, "rewind didn't revert SRAM in memory (%d vs %d)", memByte4(), oldByte);
        CHECK(host.saveGuardActive(), "guard not active after reverting SRAM");
        CHECK(diskByte4() == saved, "beginRewind didn't put the save on disk (%d)", diskByte4());

        CHECK(host.flushSram(), "flush");  // e.g. app paused right after rewinding
        CHECK(diskByte4() == saved, "pause after rewind overwrote the newer save with %d", diskByte4());

        runFrames(host, 3);
        pressA();                       // player saves again after rewinding: that one wins
        const int second = memByte4();
        CHECK(host.flushSram(), "flush 2");
        CHECK(diskByte4() == second, "new save after rewind wasn't written (%d vs %d)", diskByte4(), second);
        CHECK(!host.saveGuardActive(), "guard still active after a real save");

        playAndRecord(20);
        rb.clear(); playAndRecord(20);  // fresh history that starts before the next save
        pressA();
        const int third = memByte4();
        host.flushSram();
        playAndRecord(10);
        rewind(30);
        CHECK(host.saveGuardActive(), "guard not active (2)");
        host.unloadGame();              // bsnes saves on unload: the guard must undo that
        CHECK(diskByte4() == third, "unload after rewind overwrote the save (%d vs %d)", diskByte4(), third);
        { std::vector<uint8_t> t; CHECK(!readFile(srm + ".tmp", t), "temporary .srm.tmp left behind"); }
        std::string err;
        CHECK(host.loadGame(romPath, err), "reload: %s", err.c_str());
    });

    runTest("SAVE STATES: files round-trip, are guarded like rewind, and reject damaged files", [&] {
        const std::string statePath = scratch + "/slot1.state";
        const std::string srm = saveDir + "/den_test_pattern.srm";
        auto diskByte4 = [&]() -> int { std::vector<uint8_t> b; return readFile(srm, b) && b.size() > 4 ? b[4] : -1; };
        auto memByte4 = [&]() -> int { auto v = host.sramSnapshot(); return v.size() > 4 ? v[4] : -1; };
        runFrames(host, 10);
        std::string err;
        CHECK(host.saveStateFile(statePath, err), "save: %s", err.c_str());
        const Frame* f = runFrames(host, 2);
        std::vector<uint16_t> want(f->pixels.begin(), f->pixels.begin() + f->width * f->height);
        const int before = memByte4();

        host.setButtons(0, kPadA); runFrames(host, 2); host.setButtons(0, 0); runFrames(host, 20);  // in-game save
        const int saved = memByte4();
        CHECK(saved != before, "A didn't save");
        CHECK(host.loadStateFile(statePath, err), "load: %s", err.c_str());
        CHECK(memByte4() == before, "state didn't restore RAM");
        CHECK(diskByte4() == saved, "loading a state didn't keep the newer battery save on disk (%d)", diskByte4());
        CHECK(host.flushSram() && diskByte4() == saved, "flush after load overwrote the save");

        const Frame* g = runFrames(host, 2);
        int rows = 0;
        for (int y = 0; y < g->height; ++y)
            if (std::memcmp(&g->pixels[y * g->width], &want[y * g->width], g->width * 2) != 0) ++rows;
        CHECK(rows <= 2, "picture after loading differs in %d rows", rows);

        std::vector<uint16_t> px; int w = 0, h = 0;
        CHECK(host.copyLastFrame(px, w, h) && w == 256 && h == 224 && px.size() == 256u * 224u, "thumbnail frame %dx%d", w, h);

        { FILE* bad = std::fopen((scratch + "/bad.state").c_str(), "wb"); std::fputs("not a state", bad); std::fclose(bad); }
        CHECK(!host.loadStateFile(scratch + "/bad.state", err), "damaged file accepted");
        CHECK(!host.loadStateFile(scratch + "/missing.state", err), "missing file accepted");
    });

    runTest("INPUT: multitap players 2-5, Super Scope pointer and mouse reach the core", [&] {
        // Multitap: the core asks for players 2-5 as ports 1-4.
        host.setButtons(3, kPadStart);
        CHECK(LibretroHost::inputStateForTest(3, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_START) == 1, "player 4 Start");
        CHECK(LibretroHost::inputStateForTest(4, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_START) == 0, "player 5 unaffected");
        CHECK(LibretroHost::inputStateForTest(7, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_START) == 0, "out-of-range port");
        host.setButtons(3, 0);
        // Super Scope: aim + trigger, and the extra buttons arrive as "finger counts".
        host.setPointer(1000, -2000, true, 0);
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_X) == 1000, "pointer x");
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_Y) == -2000, "pointer y");
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED) == 1, "trigger");
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_COUNT) == 1, "trigger = 1 finger");
        host.setPointer(1000, -2000, false, 1);
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED) == 1, "cursor button presses");
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_COUNT) == 2, "cursor = 2 fingers");
        host.setPointer(0, 0, false, 4);
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_COUNT) == 4, "pause = 4 fingers");
        host.setPointer(0, 0, false, 0);
        CHECK(LibretroHost::inputStateForTest(1, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED) == 0, "released");
        // Mouse: movement adds up between reads and is consumed once.
        host.addMouseMotion(3, -2); host.addMouseMotion(4, 0);
        host.setMouseButtons(1);
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_MOUSE, 0, RETRO_DEVICE_ID_MOUSE_X) == 7, "mouse dx");
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_MOUSE, 0, RETRO_DEVICE_ID_MOUSE_Y) == -2, "mouse dy");
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_MOUSE, 0, RETRO_DEVICE_ID_MOUSE_X) == 0, "dx consumed");
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_MOUSE, 0, RETRO_DEVICE_ID_MOUSE_LEFT) == 1, "left button");
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_MOUSE, 0, RETRO_DEVICE_ID_MOUSE_RIGHT) == 0, "right button");
        host.setMouseButtons(0);
        // Plugging devices in mid-game (applied at the next frame) must keep the game running.
        host.setPortDevice(1, (1u << 8) | RETRO_DEVICE_LIGHTGUN);   // Super Scope
        host.setOption("bsnes_touchscreen_lightgun", "ON");
        runFrames(host, 3);
        host.setPortDevice(1, (1u << 8) | RETRO_DEVICE_JOYPAD);     // multitap
        host.setPortDevice(0, RETRO_DEVICE_MOUSE);
        runFrames(host, 3);
        host.setPortDevice(0, RETRO_DEVICE_JOYPAD);
        host.setPortDevice(1, RETRO_DEVICE_JOYPAD);
        host.setOption("bsnes_touchscreen_lightgun", "OFF");
        runFrames(host, 3);
        CHECK(host.framesRun() > 0, "core stopped");
    });

    runTest("AUTO-SAVE: an in-game save reaches the .srm within ~5 s, unchanged RAM isn't rewritten", [&] {
        const std::string srm = saveDir + "/den_test_pattern.srm";
        auto diskByte4 = [&]() -> int { std::vector<uint8_t> b; return readFile(srm, b) && b.size() > 4 ? b[4] : -1; };
        auto memByte4 = [&]() -> int { auto v = host.sramSnapshot(); return v.size() > 4 ? v[4] : -1; };
        const int period = static_cast<int>(LibretroHost::kAutoFlushFrames);
        // (The previous test loaded a state, so the save guard keeps the newer save on disk
        // until the game saves again: disk and memory may differ here, on purpose.)
        const int before = diskByte4();
        host.setButtons(0, kPadA); runFrames(host, 2); host.setButtons(0, 0);  // the game saves
        const int saved = memByte4();
        CHECK(saved != before, "test needs the save to differ from disk first (%d)", saved);
        runFrames(host, period + 5);
        CHECK(diskByte4() == saved, "in-game save not written automatically (disk %d, memory %d)", diskByte4(), saved);
        std::remove(srm.c_str());
        runFrames(host, period + 5);                   // nothing changed: no write
        { std::vector<uint8_t> t; CHECK(!readFile(srm, t), "unchanged battery RAM was written again"); }
        CHECK(host.flushSram() && diskByte4() == saved, "put the file back");
        { std::vector<uint8_t> t; CHECK(!readFile(srm + ".tmp", t), "temporary .srm.tmp left behind"); }
    });

    runTest("CHEATS: a Pro Action Replay code freezes the frame counter", [&] {
        auto twoFramesSame = [&] { uint64_t a = frameHash(*runFrames(host, 1)); return a == frameHash(*runFrames(host, 1)); };
        CHECK(!twoFramesSame(), "picture should be moving before the cheat");
        host.cheatReset();
        host.cheatSet(0, true, "7e001000");  // RAM $7E0010 (frame counter) always reads 00
        runFrames(host, 2);
        CHECK(twoFramesSame(), "cheat had no effect");
        host.cheatReset();
        runFrames(host, 2);
        CHECK(!twoFramesSame(), "cheat still active after reset");
    });

    host.unloadGame();
    host.closeCore();
    std::fprintf(stderr, "\n%d checks, %d failures\n", g_checks, g_failures);
    return g_failures == 0 ? 0 : 1;
}
