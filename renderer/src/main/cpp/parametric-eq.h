#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <limits>

// Three independent RBJ peaking biquads, owned entirely by the audio thread.
class ParametricEq {
public:
  static constexpr int bands = 3;
  using Controls = std::array<uint32_t, bands>;

  static constexpr uint32_t pack(int frequency, int gainDb, int qTenths) {
    return static_cast<uint32_t>(std::clamp(frequency, 20, 12000))
        | (static_cast<uint32_t>(std::clamp(gainDb, -12, 6) + 12) << 14)
        | (static_cast<uint32_t>(std::clamp(qTenths, 3, 60)) << 19);
  }

  static constexpr Controls defaults() {
    return {pack(120, 0, 10), pack(1000, 0, 10), pack(6000, 0, 10)};
  }

  void reset() {
    for (auto& band : filters) band.z1 = band.z2 = {};
  }

  template <typename Sample>
  void process(Sample* data, int frames, int channels, int rate, const Controls& controls) {
    if (channels < 1 || channels > 2 || rate < 1000 || frames <= 0) return;
    if (rate != lastRate || controls != lastControls || channels != lastChannels) {
      if (rate != lastRate || channels != lastChannels) reset();
      double boost = 0;
      active = false;
      for (int i = 0; i < bands; ++i) {
        const uint32_t packed = controls[i];
        const int gain = static_cast<int>((packed >> 14) & 31) - 12;
        auto& band = filters[i];
        if (gain == 0) {
          band.enabled = false;
          band.z1 = band.z2 = {};
          continue;
        }
        active = band.enabled = true;
        const double f = std::clamp<double>(packed & 16383, 20.0, rate * 0.45);
        const double q = std::clamp<double>((packed >> 19) & 63, 3, 60) / 10.0;
        const double a = std::pow(10.0, gain / 40.0);
        const double w = 6.283185307179586 * f / rate;
        const double alpha = std::sin(w) / (2.0 * q);
        const double a0 = 1 + alpha / a;
        band.b0 = (1 + alpha * a) / a0;
        band.b1 = band.a1 = -2 * std::cos(w) / a0;
        band.b2 = (1 - alpha * a) / a0;
        band.a2 = (1 - alpha / a) / a0;
        boost += std::max(0, gain);
      }
      headroom = std::pow(10.0, -boost / 20.0);
      lastRate = rate;
      lastChannels = channels;
      lastControls = controls;
    }
    if (!active) return;
    constexpr double scale = static_cast<double>(std::numeric_limits<Sample>::max()) + 1.0;
    for (int frame = 0; frame < frames; ++frame) {
      for (int ch = 0; ch < channels; ++ch) {
        const int index = frame * channels + ch;
        double value = data[index] / scale * headroom;
        for (auto& band : filters) {
          if (!band.enabled) continue;
          const double output = band.b0 * value + band.z1[ch];
          band.z1[ch] = band.b1 * value - band.a1 * output + band.z2[ch];
          band.z2[ch] = band.b2 * value - band.a2 * output;
          value = output;
        }
        data[index] = static_cast<Sample>(std::clamp(value * scale, -scale, scale - 1.0));
      }
    }
  }

private:
  struct Band {
    bool enabled = false;
    double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    std::array<double, 2> z1{}, z2{};
  };

  std::array<Band, bands> filters{};
  Controls lastControls = defaults();
  double headroom = 1;
  int lastRate = 0, lastChannels = 0;
  bool active = false;
};
