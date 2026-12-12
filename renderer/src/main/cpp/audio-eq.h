#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <limits>

// Audio-thread-only state. Exact bypass at flat response; no memory allocation.
class AudioEq {
public:
  static constexpr uint32_t flat = 12 | (12 << 5) | (12 << 10);

  static uint32_t pack(int low, int mid, int high, int echo = 0) {
    return static_cast<uint32_t>(std::clamp(low, -12, 6) + 12)
        | (static_cast<uint32_t>(std::clamp(mid, -12, 6) + 12) << 5)
        | (static_cast<uint32_t>(std::clamp(high, -12, 6) + 12) << 10)
        | (static_cast<uint32_t>(std::clamp(echo, 0, 30)) << 15);
  }

  void reset() {
    delayPosition = delayFilled = 0;
    for (int channel = 0; channel < 2; ++channel) {
      lower[channel] = upper[channel] = 0.0;
    }
  }

  template <typename Sample>
  void process(Sample* data, int frames, int channels, int rate, uint32_t controls) {
    if (channels < 1 || channels > 2 || rate <= 0) return;
    if (controls == flat) {
      reset();
      return;
    }
    if (rate != lastRate || channels != lastChannels || controls != lastControls) {
      if (rate != lastRate || channels != lastChannels) reset();
      echoMix = ((controls >> 15) & 31) / 100.0;
      if (echoMix == 0.0) delayPosition = delayFilled = 0;
      delayFrames = std::clamp(rate * 18 / 100, 1, maxDelayFrames);
      const auto gain = [](uint32_t value) {
        return std::pow(10.0, (static_cast<int>(value & 31) - 12) / 20.0);
      };
      lowGain = gain(controls);
      midGain = gain(controls >> 5);
      highGain = gain(controls >> 10);
      // Prevent clipping from a boosted band by reserving matching headroom.
      const double headroom = std::max({1.0, lowGain, midGain, highGain});
      lowGain /= headroom;
      midGain /= headroom;
      highGain /= headroom;
      const double twoPi = 6.283185307179586;
      lowAlpha = 1.0 - std::exp(-twoPi * 250.0 / rate);
      highAlpha = 1.0 - std::exp(-twoPi * std::min(3500.0, rate * 0.4) / rate);
      lastRate = rate;
      lastChannels = channels;
      lastControls = controls;
    }
    constexpr double scale = static_cast<double>(std::numeric_limits<Sample>::max()) + 1.0;
    for (int frame = 0; frame < frames; ++frame) {
      for (int channel = 0; channel < channels; ++channel) {
        const int index = frame * channels + channel;
        const double input = data[index] / scale;
        lower[channel] += lowAlpha * (input - lower[channel]);
        upper[channel] += highAlpha * (input - upper[channel]);
        double result = lower[channel] * lowGain
            + (upper[channel] - lower[channel]) * midGain
            + (input - upper[channel]) * highGain;
        if (echoMix > 0.0) {
          const int slot = delayPosition * 2 + channel;
          const double delayed = delayFilled == delayFrames ? delay[slot] : 0.0;
          delay[slot] = result;
          result = result * (1.0 - echoMix) + delayed * echoMix;
        }
        const double bounded = std::clamp(result * scale, -scale, scale - 1.0);
        data[index] = static_cast<Sample>(bounded);
      }
      if (echoMix > 0.0) {
        delayPosition = (delayPosition + 1) % delayFrames;
        delayFilled = std::min(delayFilled + 1, delayFrames);
      }
    }
  }

private:
  static constexpr int maxDelayFrames = 34560;
  std::array<double, maxDelayFrames * 2> delay{};
  int delayFrames = 1, delayPosition = 0, delayFilled = 0;
  double echoMix = 0.0;
  int lastRate = 0, lastChannels = 0;
  uint32_t lastControls = flat;
  double lower[2]{}, upper[2]{};
  double lowAlpha = 0.0, highAlpha = 0.0;
  double lowGain = 1.0, midGain = 1.0, highGain = 1.0;
};
