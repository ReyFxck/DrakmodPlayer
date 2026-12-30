#include "audio.h"
#include "audio-eq.h"
#include "parametric-eq.h"
#include "crossfade.h"
#include "log.h"
#include <algorithm>
#include <atomic>
#include <cstring>
#include <memory>
#include <array>
#include <vector>
#include <oboe/Oboe.h>
#include <pthread.h>
#include <sched.h>
#include <time.h>

#define TAG "DrakPlayer Oboe"

#define lock() pthread_mutex_lock(&mutex)
#define unlock() pthread_mutex_unlock(&mutex)

// mirror XMP_FORMAT_MONO / XMP_FORMAT_32BIT without pulling xmp.h into the audio layer
constexpr int FORMAT_MONO = 1 << 2;
constexpr int FORMAT_32BIT = 1 << 3;

static const char* apiName(oboe::AudioApi api) {
  return api == oboe::AudioApi::AAudio ? "AAudio" : api == oboe::AudioApi::OpenSLES ? "OpenSL ES" : "Unknown";
}

// true = callback calls the render callback; false = output silence
static std::atomic<bool> playing(false);
// true while inside onAudioReady; paired with `playing` via seq_cst so a drain can never miss a running render
static std::atomic<bool> in_callback(false);
// set by callback when the render callback returns < 0 (module ended)
static std::atomic<bool> module_ended(false);
// set by onErrorAfterClose when Oboe reports ErrorDisconnected
static std::atomic<bool> audio_disconnected(false);
// installed by the active backend (render_xmp / renderOpenMpt); nullptr = silence
static std::atomic<AudioRenderCallback> render_callback(nullptr);
static std::atomic<int32_t> underrun_count(0);
static std::atomic<uint32_t> eq_controls(AudioEq::flat);
static AudioEq equalizer;
static ParametricEq parametric;
static std::atomic<uint32_t> parametric_controls[ParametricEq::bands] = {
    ParametricEq::pack(120, 0, 10), ParametricEq::pack(1000, 0, 10), ParametricEq::pack(6000, 0, 10)
};
// Per-stream gain ramp. Controller only publishes atomics; the audio thread owns gain.
static std::atomic<uint32_t> fade_generation(0);
static std::atomic<bool> fade_out(false);
static std::atomic<bool> fade_silent(false);
static uint32_t audio_fade_generation = 0;
static int32_t gain_q16 = 0;

// The outgoing decoder renders its remaining PCM before it is destroyed. The
// audio thread overlaps that independent signal with the incoming decoder.
static std::vector<int32_t> crossfade_tail;
static size_t crossfade_offset = 0;
static int crossfade_rate = 0, crossfade_channels = 0;
template<class Sample>
static void mix_crossfade(Sample* pcm, int frames, int channels, int rate) {
  if (crossfade_offset >= crossfade_tail.size()) return;
  if (channels != crossfade_channels || rate != crossfade_rate) {
    crossfade_offset = crossfade_tail.size();
    return;
  }
  drak::mixOverlap(pcm, frames, channels, crossfade_tail.data(), crossfade_tail.size(), crossfade_offset);
}

template<typename Sample>
static void apply_transition(Sample* pcm, int frames, int channels, int rate) {
  const auto generation = fade_generation.load(std::memory_order_acquire);
  if (generation != audio_fade_generation) {
    audio_fade_generation = generation;
    gain_q16 = 0;
  }
  const int32_t target = fade_out.load(std::memory_order_acquire) ? 0 : 65536;
  const int32_t step = 65536 / (rate / 40 + 1) + 1; // approximately 25 ms
  if (gain_q16 == 65536 && target == 65536) return;
  for (int f = 0; f < frames; ++f) {
    if (gain_q16 < target) gain_q16 = std::min(target, gain_q16 + step);
    else if (gain_q16 > target) gain_q16 = std::max(target, gain_q16 - step);
    for (int c = 0; c < channels; ++c) {
      const int i = f * channels + c;
      pcm[i] = static_cast<Sample>((static_cast<int64_t>(pcm[i]) * gain_q16) / 65536);
    }
  }
  if (target == 0 && gain_q16 == 0) fade_silent.store(true, std::memory_order_release);
}

void fade_out_for_transition(void) {
  if (!playing.load(std::memory_order_acquire) || module_ended.load(std::memory_order_acquire)) return;
  fade_silent.store(false, std::memory_order_release);
  fade_out.store(true, std::memory_order_release);
  // Engine thread only; bounded even when the device has disconnected or stopped callbacks.
  const timespec interval{0, 2000000};
  for (int i = 0; i < 30 && !fade_silent.load(std::memory_order_acquire) &&
       !module_ended.load(std::memory_order_acquire); ++i) {
    nanosleep(&interval, nullptr);
  }
}

// A dedicated single-writer PCM tap, enabled only while the spectrum is visible.
// Lock-free 32-bit atomics work on both supported ARM ABIs. No FFT on the audio thread.
constexpr uint32_t SPECTRUM_CAPACITY = 16384;
static std::atomic<bool> spectrum_enabled(false);
static std::atomic<uint32_t> spectrum_written(0);
static std::atomic<int32_t> spectrum_rate(0);
static std::atomic<uint32_t> spectrum_pcm[SPECTRUM_CAPACITY]{};
static std::atomic<uint32_t> spectrum_start(0);

void set_spectrum_capture(int enabled) {
  if (enabled) spectrum_start.store(spectrum_written.load(std::memory_order_acquire),
                                    std::memory_order_release);
  spectrum_enabled.store(enabled != 0, std::memory_order_release);
  if (!enabled) spectrum_rate.store(0, std::memory_order_release);
}

template<class Sample>
static void capture_spectrum(const Sample* audio, int frames, int channels, int rate) {
  if (!spectrum_enabled.load(std::memory_order_acquire) || channels <= 0) return;
  uint32_t pos = spectrum_written.load(std::memory_order_relaxed);
  for (int f = 0; f < frames; ++f) {
    int64_t left = audio[f * channels];
    int64_t right = audio[f * channels + (channels > 1 ? 1 : 0)];
    if (sizeof(Sample) == 4) {
      left /= 65536;
      right /= 65536;
    }
    const uint32_t packed = static_cast<uint16_t>(left) |
      (static_cast<uint32_t>(static_cast<uint16_t>(right)) << 16);
    spectrum_pcm[pos++ & (SPECTRUM_CAPACITY - 1)].store(packed, std::memory_order_relaxed);
  }
  spectrum_rate.store(rate, std::memory_order_relaxed);
  spectrum_written.store(pos, std::memory_order_release);
}

static int read_spectrum(int16_t* output, int count, bool stereo) {
  if (!output || count <= 0 || count > 8192 ||
      !spectrum_enabled.load(std::memory_order_acquire) ||
      !playing.load(std::memory_order_acquire)) return 0;
  const uint32_t end = spectrum_written.load(std::memory_order_acquire);
  const int rate = spectrum_rate.load(std::memory_order_relaxed);
  if (end - spectrum_start.load(std::memory_order_acquire) < static_cast<uint32_t>(count) ||
      rate <= 0) return 0;
  for (int i = 0; i < count; ++i) {
    const uint32_t packed = spectrum_pcm[(end - count + i) & (SPECTRUM_CAPACITY - 1)]
      .load(std::memory_order_relaxed);
    const int16_t left = static_cast<int16_t>(packed & 0xffff);
    const int16_t right = static_cast<int16_t>(packed >> 16);
    if (stereo) {
      output[2*i] = left;
      output[2*i+1] = right;
    } else {
      output[i] = static_cast<int16_t>((static_cast<int32_t>(left) + right) / 2);
    }
  }
  if (spectrum_written.load(std::memory_order_acquire) - end >= SPECTRUM_CAPACITY - count) return 0;
  return rate;
}

int read_spectrum_pcm(int16_t* output, int count) {
  return read_spectrum(output, count, false);
}

int read_spectrum_stereo(int16_t* output, int frames) {
  return read_spectrum(output, frames, true);
}


uint32_t get_audio_eq() {
  return eq_controls.load(std::memory_order_relaxed);
}

void set_audio_eq(int low, int mid, int high, int echo) {
  eq_controls.store(AudioEq::pack(low, mid, high, echo), std::memory_order_relaxed);
}

uint32_t get_parametric_eq(int band) {
  if (band < 0 || band >= ParametricEq::bands) return 0;
  return parametric_controls[band].load(std::memory_order_relaxed);
}

void set_parametric_eq(int band, int freq, int gain, int qTenths) {
  if (band < 0 || band >= ParametricEq::bands) return;
  parametric_controls[band].store(ParametricEq::pack(freq, gain, qTenths), std::memory_order_relaxed);
}

// Never destroyed: callers lock it outside the open/close window.
static pthread_mutex_t mutex = PTHREAD_MUTEX_INITIALIZER;
static std::shared_ptr<oboe::AudioStream> audio_stream; // written under mutex
static int actual_channels = 2;
static int effective_format_flags = 0;
static int requested_buffer_ms = 0;

// audio thread only
static int64_t render_frame = 0;

// Output position anchor, extrapolated between refreshes; under mutex.
constexpr int64_t ANCHOR_REFRESH_NS = 50'000'000;
static int64_t anchor_frame = -1;
static int64_t anchor_ns = 0;
static int64_t anchor_taken_ns = 0;

static int64_t now_ns() {
  timespec t{};
  clock_gettime(CLOCK_MONOTONIC, &t);
  return t.tv_sec * 1000000000LL + t.tv_nsec;
}

void note_underrun() {
  underrun_count.fetch_add(1, std::memory_order_relaxed);
}

// Asks Oboe for roughly `ms` of buffering. Oboe clamps to the device's capacity range.
static void apply_buffer_size(const std::shared_ptr<oboe::AudioStream>& stream, int ms) {
  if (!stream || ms <= 0) return;
  const int32_t frames = static_cast<int32_t>(static_cast<int64_t>(stream->getSampleRate()) * ms / 1000);
  auto result = stream->setBufferSizeInFrames(frames);
  if (result) {
    LOG_INFO("Buffer size: requested %d ms (%d frames), got %d frames (capacity %d)",
      ms, frames, result.value(), stream->getBufferCapacityInFrames());
  } else {
    LOG_WARN("setBufferSizeInFrames(%d) failed: %s", frames, oboe::convertToText(result.error()));
  }
}

// Spin until the current callback invocation finishes (at most one burst period, ~5ms).
static void wait_for_callback() {
  while (in_callback.load(std::memory_order_seq_cst)) sched_yield();
}

class AudioCallback : public oboe::AudioStreamDataCallback,
                      public oboe::AudioStreamErrorCallback {
public:
  oboe::DataCallbackResult onAudioReady(oboe::AudioStream* audioStream, void* audioData, int32_t numFrames) override {
    in_callback.store(true, std::memory_order_seq_cst);

    const int numChannels = audioStream->getChannelCount();
    const int bytesPerSample = (audioStream->getFormat() == oboe::AudioFormat::I32) ? 4 : 2;
    const int numBytes = numFrames * numChannels * bytesPerSample;

    AudioRenderCallback callback = render_callback.load(std::memory_order_acquire);
    if (playing.load(std::memory_order_seq_cst) && callback != nullptr) {
      render_frame = audioStream->getFramesWritten();
      timespec t0{};
      clock_gettime(CLOCK_MONOTONIC, &t0);
      int ret = callback(audioData, numFrames, numChannels, bytesPerSample);
      if (ret >= 0) {
        if (crossfade_offset < crossfade_tail.size()) {
          // The crossfade itself is the transition; do not attenuate it twice.
          audio_fade_generation = fade_generation.load(std::memory_order_acquire);
          gain_q16 = 65536;
          if (bytesPerSample == 4) mix_crossfade(static_cast<int32_t*>(audioData), numFrames, numChannels, audioStream->getSampleRate());
          else mix_crossfade(static_cast<int16_t*>(audioData), numFrames, numChannels, audioStream->getSampleRate());
        }
        const uint32_t controls = get_audio_eq();
        ParametricEq::Controls parametricControls{};
        for (int band = 0; band < ParametricEq::bands; ++band) {
          parametricControls[band] = get_parametric_eq(band);
        }
        if (bytesPerSample == 4) {
          equalizer.process(static_cast<int32_t*>(audioData), numFrames, numChannels,
                            audioStream->getSampleRate(), controls);
          parametric.process(static_cast<int32_t*>(audioData), numFrames, numChannels,
                             audioStream->getSampleRate(), parametricControls);
          apply_transition(static_cast<int32_t*>(audioData), numFrames, numChannels,
                           audioStream->getSampleRate());
          capture_spectrum(static_cast<int32_t*>(audioData), numFrames, numChannels,
                           audioStream->getSampleRate());
        } else {
          equalizer.process(static_cast<int16_t*>(audioData), numFrames, numChannels,
                            audioStream->getSampleRate(), controls);
          parametric.process(static_cast<int16_t*>(audioData), numFrames, numChannels,
                             audioStream->getSampleRate(), parametricControls);
          apply_transition(static_cast<int16_t*>(audioData), numFrames, numChannels,
                           audioStream->getSampleRate());
          capture_spectrum(static_cast<int16_t*>(audioData), numFrames, numChannels,
                           audioStream->getSampleRate());
        }
      }
      timespec t1{};
      clock_gettime(CLOCK_MONOTONIC, &t1);
      // Rendering that takes longer than the audio it produced can't keep up: an app-side glitch.
      const int64_t spent_ns = (t1.tv_sec - t0.tv_sec) * 1000000000LL + (t1.tv_nsec - t0.tv_nsec);
      const int64_t budget_ns = static_cast<int64_t>(numFrames) * 1000000000LL / audioStream->getSampleRate();
      if (spent_ns > budget_ns) note_underrun();
      if (ret < 0) {
        module_ended.store(true, std::memory_order_release);
        memset(audioData, 0, numBytes);
      }
    } else {
      equalizer.reset();
      parametric.reset();
      memset(audioData, 0, numBytes);
    }

    in_callback.store(false, std::memory_order_seq_cst);
    return oboe::DataCallbackResult::Continue;
  }

  // Runs on Oboe's error thread, not the audio thread; touches only atomics.
  void onErrorAfterClose(oboe::AudioStream* oboeStream, oboe::Result error) override {
    LOG_ERROR("Stream closed due to error: %s", oboe::convertToText(error));
    if (error == oboe::Result::ErrorDisconnected) audio_disconnected.store(true, std::memory_order_release);
  }
};

// Stateless and never deleted: Oboe may still call into it from its error thread after close().
static AudioCallback audio_callback;

void set_render_callback(AudioRenderCallback callback) {
  render_callback.store(callback, std::memory_order_release);
}

void set_playing(int val) {
  if (!val) {
    playing.store(false, std::memory_order_seq_cst);
    wait_for_callback();
    spectrum_start.store(0, std::memory_order_release);
    spectrum_written.store(0, std::memory_order_release);
    spectrum_rate.store(0, std::memory_order_release);
  } else {
    if (!playing.load(std::memory_order_seq_cst) || fade_out.load(std::memory_order_acquire)) {
      fade_out.store(false, std::memory_order_release);
      fade_generation.fetch_add(1, std::memory_order_release);
    }
    module_ended.store(false, std::memory_order_release);
    playing.store(true, std::memory_order_seq_cst);
  }
}

int pause_render() {
  bool was = playing.exchange(false, std::memory_order_seq_cst);
  wait_for_callback();
  return was ? 1 : 0;
}

// Controller thread only, after draining the actual callback. Allocate before
// stopping playback, and render in ordinary burst-sized chunks.
int prepare_crossfade(int milliseconds) {
  clear_crossfade();
  if (milliseconds <= 0 || !playing.load() || module_ended.load()) return 0;
  lock();
  auto stream = audio_stream;
  unlock();
  if (!stream) return 0;
  const int rate = stream->getSampleRate();
  const int channels = stream->getChannelCount();
  const int bytes = stream->getFormat() == oboe::AudioFormat::I32 ? 4 : 2;
  if (rate < 8000 || rate > 192000 || channels < 1 || channels > 2) return 0;
  const int target = rate * std::clamp(milliseconds, 0, 3000) / 1000;
  std::vector<int32_t> captured(static_cast<size_t>(target) * channels);
  std::array<int16_t, 512 * 2> pcm16{};
  std::array<int32_t, 512 * 2> pcm32{};
  if (!pause_render()) return 0;
  auto callback = render_callback.load(std::memory_order_acquire);
  int done = 0;
  if (callback) {
    while (done < target) {
      int count = std::min(512, target - done);
      void* buffer = bytes == 4 ? static_cast<void*>(pcm32.data()) : static_cast<void*>(pcm16.data());
      if (callback(buffer, count, channels, bytes) < 0) break;
      for (int i = 0; i < count * channels; ++i)
        captured[done * channels + i] = bytes == 4 ? pcm32[i] : static_cast<int32_t>(pcm16[i]) * 65536;
      done += count;
    }
  }
  captured.resize(static_cast<size_t>(done) * channels);
  crossfade_tail.swap(captured);
  crossfade_offset = 0;
  crossfade_rate = rate;
  crossfade_channels = channels;
  // The following load owns the stopped stream and will resume it on success.
  return done > 0;
}

void clear_crossfade(void) {
  const int was = pause_render();
  crossfade_offset = crossfade_tail.size();
  resume_render(was);
}

void resume_render(int was_playing) {
  if (was_playing) playing.store(true, std::memory_order_seq_cst);
}

int64_t audio_render_frame() {
  return render_frame;
}

int64_t audio_presented_frame() {
  const int64_t now = now_ns();
  lock();
  if (!audio_stream) {
    unlock();
    return -1;
  }
  const int64_t written = audio_stream->getFramesWritten();
  if (anchor_frame < 0 || now - anchor_taken_ns > ANCHOR_REFRESH_NS) {
    int64_t frame = 0, time = 0;
    if (audio_stream->getTimestamp(CLOCK_MONOTONIC, &frame, &time) == oboe::Result::OK) {
      anchor_frame = frame;
      anchor_ns = time;
    } else {
      // No timestamps (OpenSL ES, or just started): assume a full buffer ahead of the output.
      anchor_frame = written - audio_stream->getBufferSizeInFrames();
      if (anchor_frame < 0) anchor_frame = 0;
      anchor_ns = now;
    }
    anchor_taken_ns = now;
  }
  int64_t frame = anchor_frame + (now - anchor_ns) * audio_stream->getSampleRate() / 1000000000LL;
  unlock();
  if (frame > written) frame = written;
  return frame < 0 ? 0 : frame;
}

int has_module_ended() {
  return module_ended.load(std::memory_order_acquire) ? 1 : 0;
}

void clear_module_ended() {
  module_ended.store(false, std::memory_order_release);
}

int has_audio_disconnected() {
  return audio_disconnected.load(std::memory_order_acquire) ? 1 : 0;
}

static void oboe_close() {
  lock();
  if (audio_stream) {
    audio_stream->stop();
    audio_stream->close();
    audio_stream.reset();
  }
  unlock();
}

static int oboe_open(int sample_rate, int performance_mode, int channel_count, int audio_api, int format_flags) {
  oboe_close(); // a previous stream (e.g. after disconnect) must be fully closed before reusing the callback

  oboe::AudioStreamBuilder builder;

  const auto pMode = performance_mode == 1   ? oboe::PerformanceMode::None
                     : performance_mode == 2 ? oboe::PerformanceMode::PowerSaving
                                             : oboe::PerformanceMode::LowLatency;

  const auto cCount = (channel_count == 1) ? oboe::ChannelCount::Mono : oboe::ChannelCount::Stereo;

  const auto aApi = audio_api == 1 ? oboe::AudioApi::AAudio : audio_api == 2 ? oboe::AudioApi::OpenSLES : oboe::AudioApi::Unspecified;

  const auto oboeFormat = (format_flags & FORMAT_32BIT) ? oboe::AudioFormat::I32 : oboe::AudioFormat::I16;

  builder.setDirection(oboe::Direction::Output)
    ->setAudioApi(aApi)
    ->setChannelCount(cCount)
    ->setDataCallback(&audio_callback)
    ->setErrorCallback(&audio_callback)
    ->setFormat(oboeFormat)
    ->setPerformanceMode(pMode)
    ->setSampleRate(sample_rate)
    ->setSharingMode(oboe::SharingMode::Shared);

  // The capacity is an upper bound for setBufferSizeInFrames(); request enough to
  // honour the user's buffer preference (the device may still hand back less).
  if (requested_buffer_ms > 0 && sample_rate > 0) {
    builder.setBufferCapacityInFrames(static_cast<int32_t>(static_cast<int64_t>(sample_rate) * requested_buffer_ms / 1000));
  }

  std::shared_ptr<oboe::AudioStream> stream;
  oboe::Result result = builder.openStream(stream);
  if (result != oboe::Result::OK || !stream) {
    LOG_ERROR("Failed to open stream: %s", oboe::convertToText(result));
    return -1;
  }

  audio_disconnected.store(false, std::memory_order_release);
  underrun_count.store(0, std::memory_order_relaxed);
  actual_channels = stream->getChannelCount();
  apply_buffer_size(stream, requested_buffer_ms);

  lock();
  audio_stream = stream;
  anchor_frame = -1;
  unlock();

  const char* sharingMode = (stream->getSharingMode() == oboe::SharingMode::Exclusive) ? "Exclusive" : "Shared";

  LOG_INFO("Stream opened: rate=%d, burst=%d, capacity=%d, sharingMode=%s, channels=%d",
    stream->getSampleRate(),
    stream->getFramesPerBurst(),
    stream->getBufferCapacityInFrames(),
    sharingMode,
    actual_channels);

  LOG_INFO("Audio API: %s", apiName(stream->getAudioApi()));

  return stream->getSampleRate();
}

void close_audio() {
  set_playing(0);
  oboe_close();
}

int get_effective_format_flags() {
  return effective_format_flags;
}

int open_audio(int rate, int buffer_ms, int performance_mode, int channel_count, int audio_api, int format_flags) {
  requested_buffer_ms = buffer_ms;

  // OpenSL ES only supports I16 and Float
  if (audio_api == 2 /* OpenSLES */ && (format_flags & FORMAT_32BIT)) {
    LOG_WARN("I32 format not supported by OpenSL ES; falling back to I16");
    format_flags &= ~FORMAT_32BIT;
  }

  set_playing(0);
  set_render_callback(nullptr); // silence until the backend installs its renderer

  int assumed_channels = (channel_count == 1) ? 1 : 2;

  int actual_rate = oboe_open(rate, performance_mode, channel_count, audio_api, format_flags);
  if (actual_rate < 0) return -1;

  if (actual_rate != rate || actual_channels != assumed_channels) {
    LOG_INFO("Buffer mismatch: rate %d->%d, channels %d->%d - reopening", rate, actual_rate, assumed_channels, actual_channels);
    actual_rate = oboe_open(actual_rate, performance_mode, channel_count, audio_api, format_flags);
    if (actual_rate < 0) return -1;
  }

  // The mixer must match what the stream actually delivers, not what was asked for.
  lock();
  const bool is_i32 = audio_stream && audio_stream->getFormat() == oboe::AudioFormat::I32;
  unlock();
  int flags = format_flags;
  flags = (actual_channels == 1) ? (flags | FORMAT_MONO) : (flags & ~FORMAT_MONO);
  flags = is_i32 ? (flags | FORMAT_32BIT) : (flags & ~FORMAT_32BIT);
  effective_format_flags = flags;

  LOG_INFO("Audio opened: requested_rate=%d, actual_rate=%d, channels=%d, format_flags=0x%x", rate, actual_rate, actual_channels, flags);

  return actual_rate;
}

int restart_audio() {
  lock();

  if (!audio_stream) {
    LOG_ERROR("restart_audio: audio_stream is null");
    unlock();
    return -1;
  }

  if (audio_stream->getState() == oboe::StreamState::Started) {
    LOG_INFO("restart_audio: stream already started");
    unlock();
    return 0;
  }

  LOG_INFO("restart_audio: starting stream");
  oboe::Result result = audio_stream->requestStart();
  unlock();

  if (result != oboe::Result::OK) {
    LOG_ERROR("Failed to start stream: %s", oboe::convertToText(result));
    return -1;
  }

  LOG_INFO("Stream started successfully");
  return 0;
}

int get_audio_stats(struct AudioStats* stats) {
  if (!stats) return -1;

  lock();
  std::shared_ptr<oboe::AudioStream> stream = audio_stream;
  if (!stream) {
    unlock();
    return -1;
  }

  stats->sample_rate = stream->getSampleRate();
  stats->frames_per_burst = stream->getFramesPerBurst();
  stats->buffer_capacity = stream->getBufferCapacityInFrames();
  stats->buffer_size = stream->getBufferSizeInFrames();
  stats->underrun_count = underrun_count.load(std::memory_order_relaxed);

  auto xRunResult = stream->getXRunCount();
  stats->xrun_count = (stream->isXRunCountSupported() && xRunResult) ? xRunResult.value() : 0;

  const auto perf = stream->getPerformanceMode();
  const auto format = stream->getFormat();
  stats->audio_api = apiName(stream->getAudioApi());
  stats->sharing_mode = stream->getSharingMode() == oboe::SharingMode::Exclusive ? "Exclusive" : "Shared";
  stats->perf_mode = perf == oboe::PerformanceMode::None ? "None" : perf == oboe::PerformanceMode::PowerSaving ? "PowerSaving" : "LowLatency";
  stats->audio_format = format == oboe::AudioFormat::I16 ? "I16" : format == oboe::AudioFormat::I32 ? "I32" : "Unknown";

  unlock();
  return 0;
}
