#include "../../renderer/src/main/cpp/parametric-eq.h"
#include <cassert>
#include <vector>

static double amplitude(int frequency, const ParametricEq::Controls& controls) {
  constexpr int rate = 48000;
  std::vector<int16_t> data(rate * 2);
  for (int i = 0; i < rate; ++i) {
    data[i * 2] = static_cast<int16_t>(10000 * std::sin(6.283185307179586 * frequency * i / rate));
  }
  ParametricEq eq;
  eq.process(data.data(), rate, 2, rate, controls);
  double sum = 0;
  for (int i = rate / 2; i < rate; ++i) {
    assert(data[i * 2 + 1] == 0);
    sum += static_cast<double>(data[i * 2]) * data[i * 2];
  }
  return std::sqrt(sum / (rate / 2));
}

int main() {
  auto flat = ParametricEq::defaults();
  auto cut = flat;
  cut[1] = ParametricEq::pack(1000, -12, 20);
  assert(amplitude(1000, cut) < amplitude(1000, flat) * 0.28);
  assert(amplitude(100, cut) > amplitude(100, flat) * 0.95);
  auto boost = flat;
  boost[1] = ParametricEq::pack(1000, 6, 10);
  assert(amplitude(1000, boost) > amplitude(100, boost) * 1.8);
  ParametricEq eq;
  std::vector<int32_t> pcm{123, -456, 789, -234};
  const auto original = pcm;
  eq.process(pcm.data(), 2, 2, 48000, flat);
  assert(pcm == original);
}
