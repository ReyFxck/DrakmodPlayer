#include "hively-validator.h"

namespace hively {
namespace {

class Reader {
 public:
  Reader(const uint8_t* data, size_t end, size_t offset) : data_(data), end_(end), pos_(offset) {}

  const uint8_t* take(size_t n) noexcept {
    if (pos_ > end_ || n > end_ - pos_) return nullptr;
    const auto* start = data_ + pos_;
    pos_ += n;
    return start;
  }

  size_t pos() const noexcept { return pos_; }

  bool string(bool required) noexcept {
    if (pos_ == end_) return !required;
    for (unsigned i = 0; i <= 127; ++i) {
      const auto* p = take(1);
      if (!p) return false;
      if (*p == 0) return true;
    }
    return false;
  }

 private:
  const uint8_t* data_;
  size_t end_;
  size_t pos_;
};

unsigned be16(const uint8_t* p) noexcept {
  return (unsigned(p[0]) << 8) | p[1];
}

} // namespace

Header validate(const uint8_t* data, size_t size) noexcept {
  if (!data || size < 14 || size > 16 * 1024 * 1024) return {};
  const bool ahx = data[0] == 'T' && data[1] == 'H' && data[2] == 'X' && data[3] <= 2;
  const bool hvl = data[0] == 'H' && data[1] == 'V' && data[2] == 'L' && data[3] <= 1;
  if (!ahx && !hvl) return {};
  const unsigned headerSize = ahx ? 14 : 16;
  if (size < headerSize) return {};
  const unsigned names = be16(data + 4);
  Header result{ahx ? Format::Ahx : Format::Hvl,
                ahx ? 4u : unsigned(data[8] >> 2) + 4,
                unsigned(data[6] & 15) * 256 + data[7],
                data[10], unsigned(data[11]) + 1, data[12], data[13]};
  if (names < headerSize || names >= size || result.channels > 16 ||
      result.positions == 0 || result.positions > 1000 ||
      result.rows == 0 || result.rows > 64 || result.instruments > 64 ||
      (hvl && data[15] > 4)) {
    return {};
  }

  Reader binary(data, names, headerSize);
  for (unsigned i = 0; i < result.subsongs; ++i) {
    const auto* p = binary.take(2);
    if (!p || be16(p) >= result.positions) return {};
  }
  for (unsigned i = 0; i < result.positions * result.channels; ++i) {
    const auto* p = binary.take(2);
    if (!p || p[0] >= result.tracks) return {};
  }
  const unsigned first = data[6] & 128 ? 1 : 0;
  for (unsigned track = first; track < result.tracks; ++track) {
    for (unsigned row = 0; row < result.rows; ++row) {
      const auto* step = binary.take(1);
      if (!step) return {};
      if (hvl && *step == 0x3f) continue;
      const auto* tail = binary.take(ahx ? 2 : 4);
      if (!tail) return {};
      const unsigned note = ahx ? *step >> 2 : *step;
      const unsigned ins = ahx ? ((*step & 3) << 4) | (tail[0] >> 4) : tail[0];
      if (note > 60 || ins > result.instruments) return {};
    }
  }

  for (unsigned instrument = 0; instrument < result.instruments; ++instrument) {
    const auto* p = binary.take(22);
    if (!p || p[0] > 64 || (p[1] & 7) > 5 ||
        p[3] > 64 || p[5] > 64 || p[8] > 64 ||
        (p[12] & 127) > 63 || p[16] > 64 || p[17] > 64) {
      return {};
    }
    const unsigned entries = p[21];
    for (unsigned i = 0; i < entries; ++i) {
      const auto* entry = binary.take(ahx ? 4 : 5);
      if (!entry) return {};
      const unsigned waveform = ahx ? ((entry[0] << 1) & 6) | (entry[1] >> 7) : entry[1] & 7;
      const unsigned note = entry[ahx ? 1 : 2] & 63;
      if (waveform > 4 || note > 60) return {};
    }
  }
  if (binary.pos() > names) return {};
  Reader strings(data, size, names);
  if (!strings.string(true)) return {};
  for (unsigned i = 0; i < result.instruments; ++i) {
    if (!strings.string(false)) return {};
  }
  return result;
}

} // namespace hively
