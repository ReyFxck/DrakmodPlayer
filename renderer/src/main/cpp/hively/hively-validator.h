#pragma once

#include <cstddef>
#include <cstdint>

namespace hively {

// Bounded structural probe for the AHX/HVL decoder. Replay also clamps runtime
// position, waveform and filter state; structural validation alone is not enough.
enum class Format { Invalid, Ahx, Hvl };

struct Header {
  Format format = Format::Invalid;
  unsigned channels = 0;
  unsigned positions = 0;
  unsigned rows = 0;
  unsigned tracks = 0;
  unsigned instruments = 0;
  unsigned subsongs = 0;
};

Header validate(const uint8_t* data, size_t size) noexcept;

} // namespace hively
