#pragma once

#include <cstddef>
#include <cstdint>

namespace hively {

// A bounded structural probe for a future AHX/HVL decoder. Success does not
// guarantee safety of the upstream replay state machine; do not enable playback
// until its dynamic indexes, arithmetic and rendering have also been audited.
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
