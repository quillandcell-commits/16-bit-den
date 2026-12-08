// 16-Bit Den - libretro frontend
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#include "emu_loop.h"

#include <algorithm>
#include <chrono>
#include <future>

namespace den {

using Clock = std::chrono::steady_clock;

void EmuLoop::start() {
    if (running_.exchange(true)) return;
    thread_ = std::thread(&EmuLoop::threadMain, this);
}

void EmuLoop::stop() {
    if (!running_.exchange(false)) return;
    cv_.notify_all();
    if (thread_.joinable()) thread_.join();
    if (inRewind_) {  // stopped mid-rewind: settle the save guard before the game unloads
        inRewind_ = false;
        host_.endRewind();
    }
    drainTasks();  // anything posted while stopping still runs, on this thread
}

void EmuLoop::setPaused(bool paused) {
    paused_.store(paused);
    cv_.notify_all();
}

void EmuLoop::setSpeedMultiplier(int multiplier) {
    if (multiplier < 1) multiplier = 1;
    speed_.store(multiplier);
    updateMute();
}

void EmuLoop::updateMute() {
    host_.setAudioMuted(speed_.load() > 1 || rewinding());
}

void EmuLoop::setRewindHeld(bool held) {
    rewindHeld_.store(held);
    updateMute();
    cv_.notify_all();
}

void EmuLoop::setRewindEnabled(bool enabled) {
    rewindEnabled_.store(enabled);
    if (!enabled) clearRewindHistory();
    updateMute();
}

void EmuLoop::setRewindConfig(size_t byteBudget, int snapshotInterval) {
    run([this, byteBudget, snapshotInterval] {
        rewind_.setByteBudget(byteBudget);
        snapshotInterval_ = snapshotInterval < 1 ? 1 : snapshotInterval;
        snapshotsAvailable_.store(rewind_.snapshotsAvailable());
    });
}

void EmuLoop::clearRewindHistory() {
    run([this] {
        rewind_.clear();
        framesSinceSnapshot_ = 0;
        snapshotsAvailable_.store(0);
    });
}

double EmuLoop::rewindSecondsAvailable() const {
    const double fps = host_.fps() > 1.0 ? host_.fps() : 60.0988;
    return double(snapshotsAvailable_.load()) * snapshotInterval_ / fps;
}

void EmuLoop::captureIfDue() {
    if (!rewindEnabled_.load()) return;
    if (++framesSinceSnapshot_ < snapshotInterval_) return;
    framesSinceSnapshot_ = 0;
    const auto start = Clock::now();
    if (!host_.serialize(stateScratch_)) return;
    rewind_.push(stateScratch_.data(), stateScratch_.size());
    snapshotsAvailable_.store(rewind_.snapshotsAvailable());
    const int micros = static_cast<int>(std::chrono::duration_cast<std::chrono::microseconds>(Clock::now() - start).count());
    captureMicros_.store((captureMicros_.load() * 7 + micros) / 8);  // smoothed
}

void EmuLoop::stepRewind() {
    const uint8_t* state = nullptr;
    size_t size = 0;
    if (rewind_.stepBack(state, size)) {
        host_.unserialize(state, size);
        host_.runFrame();  // produces the picture for this point in time (audio is muted)
        snapshotsAvailable_.store(rewind_.snapshotsAvailable());
    }
    // At the oldest snapshot: hold still, keep showing the last picture.
}

void EmuLoop::run(std::function<void()> task) {
    if (!running_.load()) {
        task();
        return;
    }
    {
        std::lock_guard<std::mutex> lock(mutex_);
        tasks_.push_back(std::move(task));
    }
    cv_.notify_all();
}

void EmuLoop::runAndWait(std::function<void()> task) {
    if (!running_.load() || std::this_thread::get_id() == thread_.get_id()) {
        task();
        return;
    }
    auto done = std::make_shared<std::promise<void>>();
    auto future = done->get_future();
    run([task = std::move(task), done]() {
        task();
        done->set_value();
    });
    future.wait();
}

void EmuLoop::drainTasks() {
    std::deque<std::function<void()>> pending;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        pending.swap(tasks_);
    }
    for (auto& t : pending) t();
}

void EmuLoop::threadMain() {
    auto nextDeadline = Clock::now();
    while (running_.load()) {
        drainTasks();
        if (paused_.load() || !host_.gameLoaded()) {
            std::unique_lock<std::mutex> lock(mutex_);
            cv_.wait_for(lock, std::chrono::milliseconds(50), [this] {
                return !running_.load() || !tasks_.empty() || (!paused_.load() && host_.gameLoaded());
            });
            nextDeadline = Clock::now();
            continue;
        }
        const bool wantRewind = rewinding();
        if (wantRewind != inRewind_) {
            inRewind_ = wantRewind;
            if (inRewind_) {
                host_.beginRewind();
            } else {
                host_.endRewind();
                framesSinceSnapshot_ = 0;
            }
            updateMute();
        }
        if (inRewind_) {
            stepRewind();
        } else {
            const int speed = speed_.load();
            for (int i = 0; i < speed && running_.load(); ++i) {
                host_.runFrame();
                captureIfDue();
            }
        }
        pace(nextDeadline);
    }
}

void EmuLoop::setAudioActiveProbe(std::function<bool()> probe) {
    run([this, probe = std::move(probe)]() mutable { audioActiveProbe_ = std::move(probe); });
}

void EmuLoop::pace(Clock::time_point& nextDeadline) {
    const double fps = host_.fps() > 1.0 ? host_.fps() : 60.0988;
    const auto framePeriod = std::chrono::duration_cast<Clock::duration>(std::chrono::duration<double>(1.0 / fps));
    const double rate = host_.sampleRate() > 1.0 ? host_.sampleRate() : 48000.0;
    const size_t target = static_cast<size_t>(rate * targetAudioMs_.load() / 1000.0);
    AudioRing& ring = host_.audio();

    bool useAudio = audioDriven_.load() && speed_.load() == 1 && !inRewind_ &&
                    (!audioActiveProbe_ || audioActiveProbe_());
    if (useAudio && audioStalled_.load()) {
        // Back to audio pacing as soon as the output reads anything again.
        if (ring.totalRead() != lastAudioReadPos_) {
            audioStalled_.store(false);
        } else {
            useAudio = false;
        }
    }

    if (useAudio) {
        // Sleep roughly as long as the sound above `target` takes to play: one or two wake-ups
        // per frame instead of a tight polling loop (battery friendly). Give up only if the
        // output stops reading for 3 frames; a large backlog that IS draining is fine.
        auto giveUp = Clock::now() + framePeriod * 3;
        size_t readPos = ring.totalRead();
        while (running_.load() && !paused_.load()) {
            const size_t available = ring.availableFrames();
            if (available <= target) break;
            const size_t nowRead = ring.totalRead();
            if (nowRead != readPos) {
                readPos = nowRead;
                giveUp = Clock::now() + framePeriod * 3;
            } else if (Clock::now() >= giveUp) {
                audioStalled_.store(true);  // output isn't reading: timer pacing until it does
                break;
            }
            const double excessSeconds = double(available - target) / rate;
            auto sleep = std::chrono::duration_cast<Clock::duration>(std::chrono::duration<double>(excessSeconds * 0.9));
            sleep = std::clamp<Clock::duration>(sleep, std::chrono::milliseconds(1), std::chrono::milliseconds(20));
            std::this_thread::sleep_for(sleep);
        }
        lastAudioReadPos_ = ring.totalRead();
        nextDeadline = Clock::now();
        return;
    }

    lastAudioReadPos_ = ring.totalRead();
    // Timer pacing (no audio output, audio stalled, or fast-forward: `speed` frames per tick).
    nextDeadline += framePeriod;
    const auto now = Clock::now();
    if (nextDeadline < now - framePeriod * 3) nextDeadline = now;  // fell far behind: resync
    std::this_thread::sleep_until(nextDeadline);
}

}  // namespace den
