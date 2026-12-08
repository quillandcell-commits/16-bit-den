// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
//
// EmuLoop: the one thread that runs the core.
//
// Pacing: when audio output is running, the loop is "audio-driven": it runs frames until the
// AudioRing holds about `targetAudioMs` of sound, then sleeps for the time the extra sound takes
// to play (one or two wake-ups per frame, not a busy loop). That keeps sound gap-free and
// automatically matches the SNES's real speed (60.0988 fps NTSC / 50.007 fps PAL).
//
// It falls back to a wall-clock timer whenever audio can't drive it: no audio output, the
// stream died and couldn't be reopened (the live check below says so), or the output stopped
// draining the ring (stalled). Audio pacing resumes by itself once sound flows again.
//
// Anything that touches the core from another thread (reset, save SRAM, save state, cheats)
// is posted with run()/runAndWait() and executed between two frames.
#pragma once

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <thread>

#include "libretro_host.h"
#include "rewind_buffer.h"

namespace den {

class EmuLoop {
public:
    explicit EmuLoop(LibretroHost& host) : host_(host) {}
    ~EmuLoop() { stop(); }

    void start();
    void stop();
    bool running() const { return running_.load(); }

    void setPaused(bool paused);
    bool paused() const { return paused_.load(); }

    // Audio output reports whether it's actually consuming the AudioRing.
    void setAudioDriven(bool audioDriven) { audioDriven_.store(audioDriven); }

    // Live check of the audio stream (e.g. AudioOutput::active), asked before every frame, so a
    // stream that dies and fails to reopen drops the loop to timer pacing at once.
    void setAudioActiveProbe(std::function<bool()> probe);

    // True while audio is wanted but the output isn't reading: the loop is on timer pacing.
    bool audioStalled() const { return audioStalled_.load(); }
    void setTargetAudioMs(int ms) { targetAudioMs_.store(ms); }

    // 1 = normal speed. 2/4 = fast-forward (audio is muted while fast-forwarding).
    void setSpeedMultiplier(int multiplier);

    // ---- Rewind ----
    // While `held` is true the loop plays the game backwards, one snapshot per display tick,
    // with sound muted. History is captured every `snapshotInterval` frames (2 = 30 Hz) into a
    // fixed byte budget. Battery saves on disk are protected (LibretroHost::beginRewind).
    void setRewindHeld(bool held);
    void setRewindEnabled(bool enabled);
    void setRewindConfig(size_t byteBudget, int snapshotInterval);
    void clearRewindHistory();  // after loading a game, reset, loading a save state
    bool rewinding() const { return rewindHeld_.load() && rewindEnabled_.load(); }
    double rewindSecondsAvailable() const;
    // Average cost of capturing one snapshot (serialize + XOR + LZ4), microseconds.
    int rewindCaptureMicros() const { return captureMicros_.load(); }

    // Runs `task` on the emulation thread between frames (or right away if the loop isn't
    // running). runAndWait blocks the caller until it has run.
    void run(std::function<void()> task);
    void runAndWait(std::function<void()> task);

private:
    void threadMain();
    void drainTasks();
    void pace(std::chrono::steady_clock::time_point& nextDeadline);
    void captureIfDue();
    void stepRewind();
    void updateMute();

    LibretroHost& host_;
    std::thread thread_;
    std::atomic<bool> running_{false};
    std::atomic<bool> paused_{false};
    std::atomic<bool> audioDriven_{false};
    std::atomic<int> targetAudioMs_{64};
    std::atomic<int> speed_{1};
    std::atomic<bool> audioStalled_{false};
    std::function<bool()> audioActiveProbe_;  // set before start(); read only on the loop thread
    size_t lastAudioReadPos_ = 0;             // loop thread only: detects a draining output

    // Rewind (buffer and counters: loop thread only; flags: any thread)
    RewindBuffer rewind_;
    std::vector<uint8_t> stateScratch_;
    int snapshotInterval_ = 2;
    int framesSinceSnapshot_ = 0;
    bool inRewind_ = false;
    std::atomic<bool> rewindHeld_{false};
    std::atomic<bool> rewindEnabled_{true};
    std::atomic<size_t> snapshotsAvailable_{0};
    std::atomic<int> captureMicros_{0};

    std::mutex mutex_;
    std::condition_variable cv_;
    std::deque<std::function<void()>> tasks_;
};

}  // namespace den
