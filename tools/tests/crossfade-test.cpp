#include "../../renderer/src/main/cpp/crossfade.h"
#include <cassert>
#include <cstdint>
#include <limits>
int main() {
  const int32_t old[] = {1000 * 65536, -1000 * 65536, 1000 * 65536, -1000 * 65536,
                          1000 * 65536, -1000 * 65536, 1000 * 65536, -1000 * 65536};
  int16_t pcm[] = {2000, -2000, 2000, -2000, 2000, -2000, 2000, -2000, 2000, -2000};
  size_t offset = 0;
  drak::mixOverlap(pcm, 2, 2, old, 8, offset);
  assert(offset == 4 && pcm[0] == 1250 && pcm[1] == -1250 && pcm[2] == 1500);
  drak::mixOverlap(pcm + 4, 3, 2, old, 8, offset);
  assert(offset == 8 && pcm[4] == 1750 && pcm[6] == 2000 && pcm[8] == 2000);
  const int32_t max = std::numeric_limits<int32_t>::max();
  const int32_t min = std::numeric_limits<int32_t>::min();
  int32_t a[] = {min, max, min, max}, b[] = {max, min, max, min};
  offset = 0;
  drak::mixOverlap(a, 2, 2, b, 4, offset);
  assert(a[0] == 0 && a[1] == 0 && a[2] == min && a[3] == max);
}
