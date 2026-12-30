#pragma once
#include <algorithm>
#include <cstddef>
#include <cstdint>

namespace drak {
// Outgoing tail stores signed Q16-scaled PCM. Both streams use the same frame
// clock and format; offset counts interleaved samples. No allocation in render.
template<class Sample>
void mixOverlap(Sample* pcm, int frames, int channels, const int32_t* tail,
                size_t size, size_t& offset) noexcept {
  if (!pcm || !tail || frames <= 0 || channels <= 0 || offset >= size ||
      size % channels || offset % channels) return;
  const size_t total = size / channels;
  const size_t start = offset / channels;
  const int overlap = static_cast<int>(std::min<size_t>(frames, total - start));
  for (int f = 0; f < overlap; ++f) {
    const int64_t incoming = static_cast<int64_t>(start + f + 1) * 65536 / total;
    for (int c = 0; c < channels; ++c) {
      int64_t old = tail[offset++];
      if (sizeof(Sample) == 2) old /= 65536;
      const int i = f * channels + c;
      pcm[i] = static_cast<Sample>((old * (65536 - incoming) +
          static_cast<int64_t>(pcm[i]) * incoming) / 65536);
    }
  }
}
} // namespace drak
