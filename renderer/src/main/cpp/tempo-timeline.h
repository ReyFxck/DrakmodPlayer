#pragma once

#include <algorithm>

// Keep seek/bookmark/loop positions in the original module timeline even when
// the decoder's elapsed output time advances at an adjusted tempo.
class TempoTimeline {
public:
  double position(double raw) const {
    return std::max(0.0, song_anchor + (raw - raw_anchor) * factor);
  }
  void change(double raw, double next) {
    song_anchor = position(raw);
    raw_anchor = raw;
    factor = next;
  }
  void seek(double raw, double original) {
    raw_anchor = raw;
    song_anchor = original;
  }
  double speed() const { return factor; }

private:
  double raw_anchor = 0.0;
  double song_anchor = 0.0;
  double factor = 1.0;
};
