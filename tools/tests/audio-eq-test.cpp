#include "../../renderer/src/main/cpp/audio-eq.h"
#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>

template <typename T>
double rms(const T& input) {
  double sum = 0;
  for (auto value : input) sum += static_cast<double>(value) * value;
  return std::sqrt(sum / input.size());
}

int main() {
  AudioEq eq;
  std::array<int16_t, 4800> wave{};
  for (int i = 0; i < static_cast<int>(wave.size()); ++i) {
    wave[i] = static_cast<int16_t>(16000 * std::sin(i * 6.2831853 * 60 / 48000));
  }
  auto original = wave;
  eq.process(wave.data(), wave.size(), 1, 48000, AudioEq::flat);
  assert(wave == original);
  eq.process(wave.data(), wave.size(), 1, 48000, AudioEq::pack(-12, 0, 0));
  assert(rms(wave) < rms(original) * 0.5);
  std::array<int32_t, 9600> stereo{};
  for (size_t i = 0; i < stereo.size(); i += 2) {
    stereo[i] = static_cast<int32_t>(original[i / 2]) * 65536;
  }
  eq.reset();
  eq.process(stereo.data(), stereo.size() / 2, 2, 48000, AudioEq::pack(6, -6, 6));
  for (size_t i = 1; i < stereo.size(); i += 2) assert(stereo[i] == 0);
  assert(AudioEq::pack(0, 0, 0) == AudioEq::flat);
  std::array<int16_t, 9000> impulse{};
  impulse[0] = 10000;
  eq.reset();
  eq.process(impulse.data(), impulse.size(), 1, 48000, AudioEq::pack(0, 0, 0, 25));
  assert(impulse[0] >= 7499 && impulse[0] <= 7501);
  assert(impulse[8640] >= 2499 && impulse[8640] <= 2501);
  assert(impulse[8639] == 0);
  return 0;
}
