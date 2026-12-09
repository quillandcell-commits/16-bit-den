// 16-Bit Den - Android audio output.
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#include "audio_output.h"

#include <algorithm>

#include "den_log.h"

namespace den {

bool AudioOutput::start(int sampleRate) {
    std::lock_guard<std::mutex> lock(mutex_);
    sampleRate_ = sampleRate;
    wanted_.store(true);
    if (stream_) return active_.load();
    return openLocked();
}

// Two bursts of buffering: low latency, still safe against glitches on most devices. Bluetooth
// headphones take audio in big uneven gulps, so "large" keeps eight bursts (capped by the stream).
static void applyBufferSizeFor(oboe::AudioStream& stream, bool large) {
    const int32_t burst = stream.getFramesPerBurst();
    int32_t frames = burst * (large ? 8 : 2);
    const int32_t capacity = stream.getBufferCapacityInFrames();
    if (capacity > 0) frames = std::min(frames, capacity);
    stream.setBufferSizeInFrames(frames);
}

void AudioOutput::applyBufferSize(oboe::AudioStream& stream) { applyBufferSizeFor(stream, largeBuffer_.load()); }

void AudioOutput::setLargeBuffer(bool large) {
    std::lock_guard<std::mutex> lock(mutex_);
    largeBuffer_.store(large);
    if (stream_) applyBufferSize(*stream_);
}

bool AudioOutput::openLocked() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setUsage(oboe::Usage::Game)
        ->setContentType(oboe::ContentType::Music)
        ->setFormat(oboe::AudioFormat::I16)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setSampleRate(sampleRate_)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        ->setDataCallback(this)
        ->setErrorCallback(this);

    std::shared_ptr<oboe::AudioStream> stream;
    oboe::Result result = builder.openStream(stream);
    if (result != oboe::Result::OK) {
        DEN_LOGE("audio: openStream failed: %s", oboe::convertToText(result));
        active_.store(false);
        return false;
    }
    applyBufferSize(*stream);
    result = paused_.load() ? oboe::Result::OK : stream->requestStart();
    if (result != oboe::Result::OK) {
        DEN_LOGE("audio: requestStart failed: %s", oboe::convertToText(result));
        stream->close();
        active_.store(false);
        return false;
    }
    stream_ = stream;
    active_.store(!paused_.load());
    DEN_LOGI("audio: %s, %d Hz, burst %d frames, %s", stream->getAudioApi() == oboe::AudioApi::AAudio ? "AAudio" : "OpenSL ES",
             stream->getSampleRate(), stream->getFramesPerBurst(),
             stream->getSharingMode() == oboe::SharingMode::Exclusive ? "exclusive" : "shared");
    return true;
}

void AudioOutput::stop() {
    std::lock_guard<std::mutex> lock(mutex_);
    wanted_.store(false);
    active_.store(false);
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
}

void AudioOutput::setPaused(bool paused) {
    std::lock_guard<std::mutex> lock(mutex_);
    paused_.store(paused);
    if (!stream_) return;
    if (paused) {
        stream_->requestPause();
        active_.store(false);
    } else {
        active_.store(stream_->requestStart() == oboe::Result::OK);
    }
}

oboe::DataCallbackResult AudioOutput::onAudioReady(oboe::AudioStream*, void* audioData, int32_t numFrames) {
    auto* out = static_cast<int16_t*>(audioData);
    ring_.read(out, static_cast<size_t>(numFrames));
    applyGainQ15(out, static_cast<size_t>(numFrames) * 2, gainQ15_.load(std::memory_order_relaxed));
    return oboe::DataCallbackResult::Continue;
}

void AudioOutput::onErrorAfterClose(oboe::AudioStream*, oboe::Result error) {
    // Headphones unplugged / Bluetooth switched: the old stream is gone, open a new one.
    DEN_LOGW("audio: stream closed (%s), reopening", oboe::convertToText(error));
    std::lock_guard<std::mutex> lock(mutex_);
    stream_.reset();
    active_.store(false);
    if (wanted_.load()) openLocked();
}

}  // namespace den
