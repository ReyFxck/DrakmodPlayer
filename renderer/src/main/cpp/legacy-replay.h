#pragma once
#include <array>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace legacy {
constexpr int CHANNELS = 16;
constexpr int WAVE = 128;

struct Channel {
  int note = 0, instrument = 0, volume = 0, pan = 128, period = 0;
  std::array<int8_t, WAVE> wave{};
};
struct Frame {
  int pos = 0, row = 0, speed = 6, bpm = 125, time = 0, sequence = 0;
  std::array<Channel, CHANNELS> channels{};
};
struct Cell { int note = 0, instrument = 0, fx = 0, param = 0, fx2 = 0, param2 = 0; };
struct Info {
  std::string title, type;
  int channels = 0, positions = 0, rows = 0, tracks = 0, restart = 0;
  std::vector<std::string> instruments;
  std::vector<std::pair<int,int>> sequences;
};
class Song {
 public:
  explicit Song(int rate) : rate(rate) { mix.fill(100); pan.fill(-1); }
  virtual ~Song() = default;
  Info info;
  virtual int render(int16_t* stereo, int frames) = 0;
  virtual bool reset(int sequence) = 0;
  virtual int seek(int ms) = 0;
  virtual Frame snapshot() const = 0;
  virtual Cell cell(int, int, int) const { return {}; }
  virtual void setMix(int ch, int vol, int p) {
    if (ch < 0 || ch >= info.channels) return;
    if (vol >= 0) mix[ch] = vol;
    if (p >= 0) pan[ch] = p;
  }
  virtual void mute(int ch, bool value) {
    if (ch >= 0 && ch < info.channels) muted[ch] = value;
  }
 protected:
  int rate;
  std::array<int, CHANNELS> mix{}, pan{};
  std::array<bool, CHANNELS> muted{};
};
// No external downloads or instrument libraries; only supplied module bytes.
bool probe(const uint8_t* data, size_t size, Info& info);
std::unique_ptr<Song> open(const uint8_t* data, size_t size, int rate);
} // namespace legacy
