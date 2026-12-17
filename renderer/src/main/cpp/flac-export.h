#pragma once
// A bounded lossless FLAC encoder for the renderer's own canonical 44.1 kHz,
// 16-bit, stereo PCM WAV output. Independent channels; constant, fixed-order-1
// Rice residual or verbatim subframes, whichever is smaller. No audio resampling.
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <vector>

namespace drakflac {
constexpr uint32_t RATE = 44100;
constexpr uint32_t BLOCK = 4096;
constexpr uint32_t MAX_FRAMES = RATE * 600;

inline uint32_t le32(const uint8_t* p) {
  return uint32_t(p[0]) | uint32_t(p[1]) << 8 | uint32_t(p[2]) << 16 | uint32_t(p[3]) << 24;
}

inline uint16_t le16(const uint8_t* p) {
  return static_cast<uint16_t>(uint16_t(p[0]) | uint16_t(p[1]) << 8);
}

struct Bits {
  std::vector<uint8_t> bytes;
  unsigned used = 0;

  void write(uint64_t value, unsigned count) {
    for (unsigned i = count; i > 0; --i) {
      if (used == 0) bytes.push_back(0);
      bytes.back() |= static_cast<uint8_t>(((value >> (i - 1)) & 1) << (7 - used));
      used = (used + 1) & 7;
    }
  }
  void align() {
    if (used) write(0, 8 - used);
  }
};

inline uint8_t crc8(const std::vector<uint8_t>& data) {
  uint8_t crc = 0;
  for (uint8_t b : data) {
    crc ^= b;
    for (int i = 0; i < 8; ++i) crc = static_cast<uint8_t>((crc << 1) ^ ((crc & 0x80) ? 0x07 : 0));
  }
  return crc;
}

inline uint16_t crc16(const std::vector<uint8_t>& data) {
  uint16_t crc = 0;
  for (uint8_t b : data) {
    crc ^= static_cast<uint16_t>(b) << 8;
    for (int i = 0; i < 8; ++i) crc = static_cast<uint16_t>((crc << 1) ^ ((crc & 0x8000) ? 0x8005 : 0));
  }
  return crc;
}

// The ten-minute input limit means frame numbers never exceed 6460.
inline void frameNumber(Bits& out, uint32_t frame) {
  if (frame < 0x80) {
    out.write(frame, 8);
  } else if (frame < 0x800) {
    out.write(0xc0 | (frame >> 6), 8);
    out.write(0x80 | (frame & 0x3f), 8);
  } else {
    out.write(0xe0 | (frame >> 12), 8);
    out.write(0x80 | ((frame >> 6) & 0x3f), 8);
    out.write(0x80 | (frame & 0x3f), 8);
  }
}

inline void subframe(Bits& out, const int16_t* samples, uint32_t count) {
  bool constant = true;
  std::array<uint32_t, BLOCK> residual{};
  for (uint32_t i = 1; i < count; ++i) {
    const int32_t delta = int32_t(samples[i]) - samples[i - 1];
    constant &= delta == 0;
    residual[i] = delta >= 0 ? uint32_t(delta) * 2 : uint32_t(-delta) * 2 - 1;
  }
  if (constant) {
    out.write(0, 8); // constant subframe
    out.write(static_cast<uint16_t>(samples[0]), 16);
    return;
  }

  // The fixed predictor has one warm-up sample and one Rice partition.
  uint64_t best = uint64_t(count) * 16;
  int bestK = -1;
  for (unsigned k = 0; k < 15; ++k) {
    uint64_t cost = 16 + 2 + 4 + 4;
    for (uint32_t i = 1; i < count && cost < best; ++i) {
      cost += (residual[i] >> k) + 1 + k;
    }
    if (cost < best) {
      best = cost;
      bestK = static_cast<int>(k);
    }
  }

  if (bestK < 0) {
    out.write(2, 8); // verbatim
    for (uint32_t i = 0; i < count; ++i) out.write(static_cast<uint16_t>(samples[i]), 16);
    return;
  }

  const unsigned k = static_cast<unsigned>(bestK);
  out.write(0x12, 8); // fixed predictor, order 1
  out.write(static_cast<uint16_t>(samples[0]), 16);
  out.write(0, 2); // Rice method
  out.write(0, 4); // one partition
  out.write(k, 4);
  for (uint32_t i = 1; i < count; ++i) {
    uint32_t quotient = residual[i] >> k;
    while (quotient >= 32) {
      out.write(0, 32);
      quotient -= 32;
    }
    out.write(0, quotient);
    out.write(1, 1);
    if (k) out.write(residual[i] & ((uint32_t(1) << k) - 1), k);
  }
}

inline bool writeAll(FILE* file, const std::vector<uint8_t>& bytes) {
  return std::fwrite(bytes.data(), 1, bytes.size(), file) == bytes.size();
}

inline bool encode(FILE* wav, FILE* flac) {
  if (!wav || !flac) return false;
  std::array<uint8_t, 44> h{};
  if (std::fread(h.data(), 1, h.size(), wav) != h.size() ||
      std::memcmp(h.data(), "RIFF", 4) || std::memcmp(h.data() + 8, "WAVEfmt ", 8) ||
      le32(h.data() + 16) != 16 || le16(h.data() + 20) != 1 ||
      le16(h.data() + 22) != 2 || le32(h.data() + 24) != RATE ||
      le16(h.data() + 32) != 4 || le16(h.data() + 34) != 16 ||
      std::memcmp(h.data() + 36, "data", 4)) return false;
  const uint32_t size = le32(h.data() + 40);
  if (size == 0 || size % 4 || size / 4 > MAX_FRAMES || le32(h.data() + 4) != size + 36) return false;
  const uint32_t total = size / 4;

  Bits stream;
  for (uint8_t b : std::array<uint8_t, 8>{'f','L','a','C',0x80,0,0,34}) stream.write(b, 8);
  stream.write(BLOCK, 16);
  stream.write(BLOCK, 16);
  stream.write(0, 24); // unknown min/max frame size
  stream.write(0, 24);
  stream.write(RATE, 20);
  stream.write(1, 3); // stereo
  stream.write(15, 5); // 16 bits
  stream.write(total, 36);
  stream.write(0, 64); // unknown MD5, allowed by FLAC
  stream.write(0, 64);
  if (!writeAll(flac, stream.bytes)) return false;

  std::array<uint8_t, BLOCK * 4> pcm{};
  std::array<int16_t, BLOCK> left{}, right{};
  uint32_t pos = 0;
  for (uint32_t index = 0; pos < total; ++index) {
    const uint32_t count = std::min(BLOCK, total - pos);
    if (std::fread(pcm.data(), 4, count, wav) != count) return false;
    for (uint32_t i = 0; i < count; ++i) {
      left[i] = static_cast<int16_t>(le16(pcm.data() + i * 4));
      right[i] = static_cast<int16_t>(le16(pcm.data() + i * 4 + 2));
    }

    Bits frame;
    frame.write(0xfff8, 16); // sync, fixed block strategy
    frame.write(0x79, 8); // explicit 16-bit block size, 44.1 kHz
    frame.write(0x18, 8); // independent stereo, 16-bit samples
    frameNumber(frame, index);
    frame.write(count - 1, 16);
    frame.write(crc8(frame.bytes), 8);
    subframe(frame, left.data(), count);
    subframe(frame, right.data(), count);
    frame.align();
    frame.write(crc16(frame.bytes), 16);
    if (!writeAll(flac, frame.bytes)) return false;
    pos += count;
  }
  return std::fflush(flac) == 0;
}
} // namespace drakflac
