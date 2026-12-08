// 16-Bit Den - Android audio output (Oboe: AAudio on Android 8.1+, OpenSL ES fallback).
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#pragma once

#include <cstring>  // before Oboe.h: some Oboe headers use memset without including it
#include <oboe/Oboe.h>

#include <atomic>
#include <memory>
#include <mutex>

#include "audio_ring.h"

namespace den {

class AudioOutput : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    explicit AudioOutput(AudioRing& ring) : ring_(ring) {}
    ~AudioOutput() override { stop(); }

    // Opens a low-latency stereo int16 stream at the core's rate (bsnes: 48 kHz). If the
    // device runs at another rate, Oboe resamples for us.
    bool start(int sampleRate);
    void stop();
    void setPaused(bool paused);
    bool active() const { return active_.load(); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    bool openLocked();

    AudioRing& ring_;
    std::mutex mutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    int sampleRate_ = 48000;
    std::atomic<bool> active_{false};
    std::atomic<bool> wanted_{false};
    std::atomic<bool> paused_{false};
};

}  // namespace den
