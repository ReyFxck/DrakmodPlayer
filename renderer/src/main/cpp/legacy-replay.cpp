#include "legacy-replay.h"
#include "hively/hively-validator.h"
extern "C" {
#include "hively/upstream/hvl_replay.h"
void hvl_play_irq(struct hvl_tune*);
void hvl_mixchunk(struct hvl_tune*, uint32, int8*, int8*, int32);
}
#undef MAX_CHANNELS
#include <algorithm>
#include <cmath>
#include <cstring>
#include <mutex>

namespace legacy {
namespace {
constexpr int64_t MAX_MS = 30 * 60 * 1000;
std::once_flag tables;

class Hively final : public Song {
 public:
  Hively(std::unique_ptr<hvl_tune, decltype(&hvl_FreeTune)> raw, bool ahx, int rate) : Song(rate), tune(std::move(raw)) {
    auto& t = *tune;
    info.title = t.ht_Name;
    info.type = ahx ? "AHX" : "HivelyTracker";
    info.channels = t.ht_Channels;
    info.positions = t.ht_PositionNr;
    info.tracks = t.ht_TrackNr + 1;
    info.rows = t.ht_TrackLength;
    info.restart = t.ht_Restart;
    for (int i = 1; i <= t.ht_InstrumentNr; ++i)
      info.instruments.emplace_back(t.ht_Instruments[i].ins_Name);
    // Duration scanning is bounded across all subsongs (a malicious song must
    // not keep the loader busy indefinitely). Unknown duration is reported as 0.
    int budget = 150000;
    for (int seq = 0; seq <= t.ht_SubsongNr; ++seq) {
      hvl_InitSubsong(&t, seq);
      int ticks = 0;
      int hz = 50 * t.ht_SpeedMultiplier;
      while (!t.ht_SongEndReached && budget > 0 && ticks < MAX_MS * hz / 1000) {
        hvl_play_irq(&t);
        ++ticks;
        --budget;
      }
      info.sequences.emplace_back(seq ? t.ht_Subsongs[seq - 1] : 0,
              t.ht_SongEndReached ? static_cast<int>(int64_t(ticks) * 1000 / hz) : 0);
    }
    reset(0);
  }
  bool reset(int seq) override {
    if (seq < 0 || seq >= static_cast<int>(info.sequences.size()) ||
        !hvl_InitSubsong(tune.get(), seq)) return false;
    samples = 0; tickFrames = 0; remainder = 0; ended = false; sequence = seq;
    visiblePos = tune->ht_PosNr; visibleRow = 0;
    for (int ch = 0; ch < info.channels; ++ch) applyMix(ch);
    return true;
  }
  int render(int16_t* out, int frames) override {
    int done = 0;
    while (done < frames) {
      if (!tickFrames && !beginTick()) break;
      const int n = std::min(tickFrames, frames - done);
      hvl_mixchunk(tune.get(), n, reinterpret_cast<int8*>(out + done * 2),
                   reinterpret_cast<int8*>(out + done * 2 + 1), 4);
      tickFrames -= n; done += n; samples += n;
    }
    return done;
  }
  int seek(int ms) override {
    int target = std::clamp<int64_t>(ms, 0, MAX_MS);
    const int duration = info.sequences[sequence].second;
    if (duration > 0) target = std::min(target, duration);
    reset(sequence);
    // Replay effects and envelopes on every tick, but avoid mixing millions
    // of discarded samples. Oscillator phase settles at the next rendered tick.
    const int64_t wanted = int64_t(target) * rate / 1000;
    while (samples < wanted) {
      if (!tickFrames && !beginTick()) break;
      const int step = static_cast<int>(std::min<int64_t>(tickFrames, wanted - samples));
      tickFrames -= step; samples += step;
    }
    return static_cast<int>(samples * 1000 / rate);
  }
  Frame snapshot() const override {
    Frame f;
    f.pos = visiblePos; f.row = visibleRow; f.speed = tune->ht_Tempo;
    f.bpm = 125; f.time = static_cast<int>(samples * 1000 / rate); f.sequence = sequence;
    for (int ch = 0; ch < info.channels; ++ch) {
      const auto& v = tune->ht_Voices[ch];
      auto& c = f.channels[ch];
      c.note = v.vc_TrackPeriod ? v.vc_TrackPeriod + 12 : 0;
      c.instrument = v.vc_Instrument ? int(v.vc_Instrument - tune->ht_Instruments) : 0;
      c.volume = muted[ch] ? 0 : std::clamp<int>(v.vc_VoiceVolume * mix[ch] / 100, 0, 64);
      c.pan = pan[ch] < 0 ? v.vc_Pan : pan[ch];
      c.period = v.vc_VoicePeriod;
      for (int i = 0; i < WAVE; ++i)
        c.wave[i] = muted[ch] ? 0 : v.vc_VoiceBuffer[i * 5] * c.volume / 64;
    }
    return f;
  }
  Cell cell(int pos, int row, int ch) const override {
    if (pos < 0 || pos >= info.positions || row < 0 || row >= info.rows ||
        ch < 0 || ch >= info.channels) return {};
    const auto& s = tune->ht_Tracks[tune->ht_Positions[pos].pos_Track[ch]][row];
    return {s.stp_Note ? s.stp_Note + 12 : 0, s.stp_Instrument, s.stp_FX, s.stp_FXParam, s.stp_FXb, s.stp_FXbParam};
  }
  void setMix(int ch, int volume, int p) override {
    Song::setMix(ch, volume, p);
    if (ch >= 0 && ch < info.channels) applyMix(ch);
  }
  void mute(int ch, bool value) override {
    Song::mute(ch, value);
    if (ch >= 0 && ch < info.channels) applyMix(ch);
  }
 private:
  std::unique_ptr<hvl_tune, decltype(&hvl_FreeTune)> tune;
  int64_t samples = 0;
  int tickFrames = 0, remainder = 0, visiblePos = 0, visibleRow = 0, sequence = 0;
  bool ended = false;
  void applyMix(int ch) {
    auto& v = tune->ht_Voices[ch];
    v.vc_UserMute = muted[ch]; v.vc_UserVolume = mix[ch]; v.vc_UserPan = pan[ch];
  }
  bool beginTick() {
    if (ended) return false;
    visiblePos = tune->ht_PosNr; visibleRow = tune->ht_NoteNr;
    hvl_play_irq(tune.get());
    ended = tune->ht_SongEndReached;
    const int hz = 50 * tune->ht_SpeedMultiplier;
    remainder += rate;
    tickFrames = remainder / hz; remainder %= hz;
    return tickFrames > 0;
  }
};

struct Event { uint32_t tick; uint8_t ch, type, a, b; };
bool parseMus(const uint8_t* d, size_t n, std::vector<Event>& events, uint32_t& length) {
  if (n < 16 || std::memcmp(d, "MUS\x1a", 4)) return false;
  auto le = [&](size_t off) { return unsigned(d[off]) | (unsigned(d[off + 1]) << 8); };
  size_t p = le(6), score = le(4);
  if (p < 16 + le(12) * 2 || p > n || score > n - p || !score) return false;
  const size_t end = p + score;
  uint32_t tick = 0;
  while (p < end) {
    uint8_t descriptor = d[p++], type = (descriptor >> 4) & 7, ch = descriptor & 15;
    if (type == 6) { length = tick; return true; }
    if (type == 5 || type == 7 || p >= end) return false;
    uint8_t a = d[p++], b = 0;
    switch (type) {
      case 0: if (a > 127) return false; break;
      case 1:
        if (a & 128) { if (p >= end || d[p] > 127) return false; b = d[p++]; }
        break;
      case 2: break;
      case 3: if (a < 10 || a > 14) return false; break;
      case 4: if (a > 9 || p >= end || d[p] > 127) return false; b = d[p++]; break;
      default: return false;
    }
    events.push_back({tick, ch, type, a, b});
    if (descriptor & 128) {
      uint32_t wait = 0;
      unsigned count = 0;
      uint8_t byte;
      do {
        if (p >= end || ++count > 4) return false;
        byte = d[p++];
        wait = wait * 128 + (byte & 127);
      } while (byte & 128);
      if (wait > MAX_MS * 140 / 1000 - tick) return false;
      tick += wait;
    }
  }
  return false; // require score end
}

class Mus final : public Song {
  struct MidiChannel { int volume = 100, expression = 127, pan = 64, bend = 128, program = 0, velocity = 64; double bendRatio = 1.0; bool sustain = false; };
  struct Voice { int ch = 0, note = 0, velocity = 0; double phase = 0, gain = 0; bool active = false, release = false, held = false; uint64_t age = 0; };
 public:
  Mus(std::vector<Event> e, uint32_t ticks, int rate) : Song(rate), events(std::move(e)), totalFrames(int64_t(ticks) * rate / 140) {
    info.type = "Doom MUS (basic synthesizer)"; info.channels = 16;
    info.sequences.emplace_back(0, ticks * 1000 / 140);
    for (int i = 0; i < 128; ++i) frequencies[i] = 440.0 * std::exp2((i - 69) / 12.0);
    reset(0);
  }
  bool reset(int seq) override {
    if (seq) return false;
    midi = {}; voices = {}; waves = {}; at = 0; sample = 0; noise = 53297;
    return true;
  }
  int seek(int ms) override {
    reset(0);
    sample = std::clamp<int64_t>(int64_t(ms) * rate / 1000, 0, totalFrames);
    dispatch();
    return sample * 1000 / rate;
  }
  int render(int16_t* pcm, int frames) override {
    int n = static_cast<int>(std::min<int64_t>(frames, totalFrames - sample));
    for (int i = 0; i < n; ++i, ++sample) {
      dispatch();
      double left = 0, right = 0;
      double channelSamples[CHANNELS]{};
      for (auto& v : voices) {
        if (!v.active) continue;
        auto& c = midi[v.ch];
        if (v.release || v.ch == 15) v.gain *= (v.ch == 15 ? 0.997 : 0.9985);
        else v.gain = std::min(1.0, v.gain + 200.0 / rate);
        if (v.gain < 0.0005 && (v.release || v.ch == 15)) { v.active = false; continue; }
        double signal;
        if (v.ch == 15) {
          noise = noise * 1664525u + 1013904223u;
          signal = (double(noise >> 16) / 32768.0 - 1.0);
        } else {
          double p = v.phase;
          // Deliberately simple original synth, not a General MIDI soundfont.
          switch ((c.program / 8) % 4) {
            case 0: signal = std::sin(p * 6.283185307179586); break;
            case 1: signal = 1.0 - 4.0 * std::abs(p - 0.5); break;
            case 2: signal = p < 0.5 ? 0.65 : -0.65; break;
            default: signal = 2.0 * p - 1.0; break;
          }
          v.phase += frequencies[v.note] * c.bendRatio / rate;
          v.phase -= std::floor(v.phase);
        }
        if (muted[v.ch]) continue;
        double value = signal * v.gain * v.velocity * c.volume * c.expression *
            mix[v.ch] * (0.10 / (127.0 * 127.0 * 127.0 * 100.0));
        const double p = pan[v.ch] < 0 ? c.pan / 127.0 : pan[v.ch] / 255.0;
        left += value * (1.0 - p); right += value * p; channelSamples[v.ch] += value;
      }
      for (int c = 0; c < CHANNELS; ++c) waves[c][sample % WAVE] =
          static_cast<int8_t>(std::clamp(channelSamples[c] * 127.0, -127.0, 127.0));
      pcm[i * 2] = int16_t(std::clamp(left * 32767.0, -32768.0, 32767.0));
      pcm[i * 2 + 1] = int16_t(std::clamp(right * 32767.0, -32768.0, 32767.0));
    }
    return n;
  }
  Frame snapshot() const override {
    Frame f; f.time = static_cast<int>(sample * 1000 / rate);
    f.speed = 0; f.bpm = 0;
    for (int ch = 0; ch < CHANNELS; ++ch) {
      auto& c = f.channels[ch]; auto& m = midi[ch];
      c.pan = pan[ch] < 0 ? m.pan * 2 : pan[ch];
      c.instrument = m.program + 1;
      for (const auto& v : voices) if (v.active && v.ch == ch && !muted[ch]) {
        c.note = v.note + 1; c.period = 1; c.volume = std::clamp(int(v.gain * v.velocity * m.volume / 252), 0, 64);
      }
      for (int i = 0; i < WAVE; ++i) c.wave[i] = waves[ch][(sample + i) % WAVE];
    }
    return f;
  }
 private:
  std::vector<Event> events;
  int64_t totalFrames, sample = 0;
  size_t at = 0;
  uint32_t noise = 53297;
  std::array<MidiChannel, CHANNELS> midi{};
  std::array<Voice, 64> voices{};
  std::array<double, 128> frequencies{};
  std::array<std::array<int8_t, WAVE>, CHANNELS> waves{};
  void dispatch() {
    while (at < events.size() && int64_t(events[at].tick) * rate <= sample * 140) {
      auto e = events[at++];
      auto& c = midi[e.ch];
      if (e.type == 0) {
        for (auto& v : voices) if (v.active && v.ch == e.ch && v.note == e.a) {
          if (c.sustain) v.held = true; else v.release = true;
        }
      } else if (e.type == 1) {
        if (e.a & 128) c.velocity = e.b;
        auto voice = std::find_if(voices.begin(), voices.end(), [](const Voice& v) { return !v.active; });
        if (voice == voices.end()) voice = std::min_element(voices.begin(), voices.end(), [](const Voice& a, const Voice& b) { return a.age < b.age; });
        *voice = Voice{e.ch, e.a & 127, c.velocity, 0, e.ch == 15 ? 1.0 : 0.002, c.velocity > 0, false, false, at};
      } else if (e.type == 2) { c.bend = e.a; c.bendRatio = std::exp2((c.bend - 128) / 768.0); }
      else if (e.type == 3) {
        if (e.a == 10 || e.a == 11) for (auto& v : voices) { if (v.ch == e.ch) v.active = false; }
        if (e.a == 14) c = MidiChannel{};
      } else if (e.type == 4) {
        switch (e.a) {
          case 0: c.program = e.b; break;
          case 3: c.volume = e.b; break;
          case 4: c.pan = e.b; break;
          case 5: c.expression = e.b; break;
          case 8: c.sustain = e.b >= 64;
            if (!c.sustain) for (auto& v : voices) if (v.ch == e.ch && v.held) { v.held = false; v.release = true; }
            break;
        }
      }
    }
  }
};
} // namespace

bool probe(const uint8_t* data, size_t size, Info& info) {
  if (!data) return false;
  const auto header = hively::validate(data, size);
  if (header.format != hively::Format::Invalid) {
    info.type = header.format == hively::Format::Ahx ? "AHX" : "HivelyTracker";
    info.title = reinterpret_cast<const char*>(data + (unsigned(data[4]) * 256 + data[5]));
    return true;
  }
  std::vector<Event> events;
  uint32_t length = 0;
  if (!parseMus(data, size, events, length) || !length) return false;
  info.type = "Doom MUS (basic synthesizer)";
  return true;
}

std::unique_ptr<Song> open(const uint8_t* data, size_t size, int rate) {
  if (!data || rate < 8000 || rate > 192000) return {};
  const auto header = hively::validate(data, size);
  if (header.format != hively::Format::Invalid) {
    std::call_once(tables, hvl_InitReplayer);
    auto* tune = hvl_ParseTune(data, static_cast<uint32_t>(size), rate, 2);
    if (tune) {
      // Keep raw ownership guarded even if construction throws.
      std::unique_ptr<hvl_tune, decltype(&hvl_FreeTune)> hold(tune, hvl_FreeTune);
      // Constructor takes ownership; allocate first so allocation failure cannot leak.
      return std::make_unique<Hively>(std::move(hold), header.format == hively::Format::Ahx, rate);
    }
  }
  std::vector<Event> events;
  uint32_t length = 0;
  if (parseMus(data, size, events, length) && length > 0)
    return std::make_unique<Mus>(std::move(events), length, rate);
  return {};
}
} // namespace legacy
