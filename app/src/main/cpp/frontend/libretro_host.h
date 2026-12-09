// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// LibretroHost: the frontend side of the libretro API. It owns the loaded core, answers the
// core's environment queries, converts video to RGB565 into a FrameBuffer, pushes audio into
// an AudioRing, and feeds input from an atomic button mask.
//
// Threading rule: every call that reaches into the core (loadGame, runFrame, reset, serialize,
// flushSram, cheats) must happen on ONE thread at a time. In the app that is the EmuLoop
// thread; tests simply call these directly from the test thread.
#pragma once

#include <atomic>
#include <cstdint>
#include <map>
#include <mutex>
#include <string>
#include <vector>

#include "audio_ring.h"
#include "core_api.h"
#include "frame_buffer.h"

namespace den {

// SNES pad bits, identical to libretro's RETRO_DEVICE_ID_JOYPAD_* numbering.
enum PadBit : uint32_t {
    kPadB = 1u << 0, kPadY = 1u << 1, kPadSelect = 1u << 2, kPadStart = 1u << 3,
    kPadUp = 1u << 4, kPadDown = 1u << 5, kPadLeft = 1u << 6, kPadRight = 1u << 7,
    kPadA = 1u << 8, kPadX = 1u << 9, kPadL = 1u << 10, kPadR = 1u << 11,
};

class LibretroHost {
public:
    // Input "ports" as the core asks for them: 0 = player 1, 1 = player 2, and with the
    // multitap in port 2 the core asks for players 2-5 as ports 1-4.
    static constexpr int kMaxPorts = 5;

    static LibretroHost& get();

    // Loads the core library and calls retro_init(). Directories must be set first.
    bool openCore(const std::string& libraryPath, std::string& error);
    void closeCore();
    bool coreOpen() const { return api_.isOpen(); }

    // systemDir: optional coprocessor firmware the user supplies themselves (never bundled).
    // saveDir:   where the core reads/writes <game>.srm battery saves.
    void setDirectories(const std::string& systemDir, const std::string& saveDir);

    // Core option override, e.g. ("bsnes_ppu_fast", "ON"). Applied on the next frame.
    void setOption(const std::string& key, const std::string& value);

    // romPath must be a real file path (.sfc/.smc). The Kotlin side copies SAF documents and
    // extracts .zip archives into the app's cache first.
    bool loadGame(const std::string& romPath, std::string& error);
    void unloadGame();  // also writes the .srm
    bool gameLoaded() const { return gameLoaded_; }

    void runFrame();
    void reset();

    // Writes the battery save (.srm) now. Returns false if the core can't.
    // Save guard: if the last rewind reverted battery RAM and the game hasn't written to it
    // since, the write is skipped so the newer save on disk survives (see beginRewind()).
    bool flushSram();

    // Called by runFrame() every few seconds: writes the .srm only if battery RAM changed since
    // the last write, so an in-game save reaches the disk within seconds, not only on pause.
    // (Competitor reviews: "my phone died and I lost hours of saves".) Skipped mid-rewind.
    static constexpr uint64_t kAutoFlushFrames = 300;  // ~5 s at 60 fps
    void autoFlushSram();

    // ---- Rewind save guard ("rewind never eats your save") ----
    // Rewinding restores the whole console, battery RAM included. These two calls bracket a
    // rewind so that the in-game save on disk is never overwritten with an older one.
    void beginRewind();
    void endRewind();
    bool saveGuardActive() const { return guardActive_; }

    // Concatenated contents of every battery-backed memory block (empty if unsupported).
    std::vector<uint8_t> sramSnapshot();

    size_t serializeSize();
    bool serialize(std::vector<uint8_t>& out);
    bool unserialize(const uint8_t* data, size_t size);

    // Save-state files (state_file.h format). Loading a state is guarded like a rewind:
    // it never overwrites a newer in-game battery save on disk.
    bool saveStateFile(const std::string& path, std::string& error);
    bool loadStateFile(const std::string& path, std::string& error);

    // Copy of the last picture the core produced (RGB565), for save-state thumbnails and
    // covers. Emulation thread only.
    bool copyLastFrame(std::vector<uint16_t>& pixels, int& width, int& height) const;

    void cheatReset();
    void cheatSet(unsigned index, bool enabled, const std::string& code);

    void setButtons(int port, uint32_t mask);
    // Buttons in [mask] auto-fire while held (pressed 2 frames, released 2 frames: 15 Hz).
    void setTurbo(uint32_t mask) { turboMask_.store(mask, std::memory_order_relaxed); }
    // What the core sees for [held] buttons on frame [frame] (pure; unit-tested).
    static uint32_t applyTurbo(uint32_t held, uint32_t turbo, uint64_t frame) {
        return ((frame >> 1) & 1u) ? (held & ~turbo) : held;
    }
    // What's plugged into SNES port 0 / 1 (libretro device ids: joypad, mouse, multitap,
    // Super Scope). Applied when a game loads and at the start of the next frame.
    void setPortDevice(int port, unsigned device);
    // Super Scope: aim point in libretro pointer units (-0x7FFF..0x7FFF across the picture),
    // whether the screen is touched (= trigger), and extra buttons (1 cursor, 2 turbo, 4 pause).
    void setPointer(int x, int y, bool down, uint32_t scopeButtons);
    // Mouse: movement since the last frame is added up here; buttons 1 left, 2 right.
    void addMouseMotion(int dx, int dy) { mouseDx_.fetch_add(dx); mouseDy_.fetch_add(dy); }
    void setMouseButtons(uint32_t buttons) { mouseButtons_.store(buttons); }
    // The core's input callback, exposed for host tests.
    static int16_t inputStateForTest(unsigned port, unsigned device, unsigned index, unsigned id) {
        return onInputState(port, device, index, id);
    }
    void setAudioMuted(bool muted) { audioMuted_.store(muted); }

    double fps() const { return avInfo_.timing.fps; }
    double sampleRate() const { return avInfo_.timing.sample_rate; }
    uint64_t framesRun() const { return framesRun_.load(); }

    FrameBuffer& frames() { return frames_; }
    AudioRing& audio() { return audio_; }

private:
    LibretroHost() = default;

    static bool onEnvironment(unsigned cmd, void* data);
    static void onVideo(const void* data, unsigned width, unsigned height, size_t pitch);
    static void onAudioSample(int16_t left, int16_t right);
    static size_t onAudioBatch(const int16_t* data, size_t frames);
    static void onInputPoll();
    static int16_t onInputState(unsigned port, unsigned device, unsigned index, unsigned id);
    static void onLog(enum retro_log_level level, const char* fmt, ...);

    void registerVariables(const retro_variable* vars);
    void applyOverrides();
    const char* variableValue(const char* key);

    CoreApi api_;
    std::string systemDir_ = ".";
    std::string saveDir_ = ".";
    retro_pixel_format pixelFormat_ = RETRO_PIXEL_FORMAT_0RGB1555;
    retro_system_av_info avInfo_{};
    bool gameLoaded_ = false;
    std::string romPath_;

    // Save guard state (emulation thread only).
    bool guardActive_ = false;
    bool rewindActive_ = false;
    uint64_t framesSinceAutoFlush_ = 0;
    std::vector<uint8_t> lastFlushedSram_;
    std::vector<uint8_t> sramBeforeRewind_;
    std::vector<uint8_t> sramAfterRewind_;
    bool sramUnchangedSinceRewind();

    // Core options: definitions come from the core, overrides from the app.
    struct Variable {
        std::vector<std::string> values;
        std::string current;
    };
    std::map<std::string, Variable> variables_;
    std::mutex overridesMutex_;                      // setOption() may come from any thread
    std::map<std::string, std::string> overrides_;   // guarded by overridesMutex_
    std::atomic<bool> overridesPending_{false};       // new overrides not yet applied
    bool variablesUpdated_ = false;                   // reported via GET_VARIABLE_UPDATE

    std::atomic<uint32_t> buttons_[kMaxPorts]{};
    std::atomic<uint32_t> turboMask_{0};
    std::atomic<unsigned> portDevice_[2]{{1u}, {1u}};  // RETRO_DEVICE_JOYPAD
    std::atomic<bool> portDevicesPending_{false};
    std::atomic<int> pointerX_{0}, pointerY_{0};
    std::atomic<bool> pointerDown_{false};
    std::atomic<uint32_t> scopeButtons_{0};
    std::atomic<int> mouseDx_{0}, mouseDy_{0};
    std::atomic<uint32_t> mouseButtons_{0};
    void applyPortDevices();
    std::atomic<bool> audioMuted_{false};
    std::atomic<uint64_t> framesRun_{0};

    FrameBuffer frames_;
    AudioRing audio_{16384};
};

}  // namespace den
