#include "../../renderer/src/main/cpp/tempo-timeline.h"
#include <cassert>
#include <cmath>

int main() {
  TempoTimeline t;
  assert(t.position(10.0) == 10.0);
  t.change(10.0, 2.0);
  assert(t.position(10.0) == 10.0);
  assert(t.position(12.0) == 14.0);
  t.change(12.0, 0.5);
  assert(t.position(16.0) == 16.0);
  t.seek(4.0, 20.0);
  assert(t.position(8.0) == 22.0);
  t.seek(0.0, 0.0);
  assert(t.position(2.0) == 1.0);
}
