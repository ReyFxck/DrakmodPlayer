// Synthetic format fixtures only, not recordings or existing songs.
#define main validator_main
#include "hively-validator-test.cpp"
#undef main
#include "../../renderer/src/main/cpp/legacy-replay.h"
extern "C" {
#include "../../renderer/src/main/cpp/hively/upstream/hvl_replay.h"
void hvl_play_irq(hvl_tune*);
}
#include <algorithm>
#include <cstring>
int main() {
  validator_main();
  for (bool isHvl : {false, true}) {
    auto data = fixture(isHvl, true);
    if (isHvl) data[14] = 100;
    auto song = legacy::open(data.data(), data.size(), 44100);
    assert(song && song->info.channels == 4 && song->info.rows == 1);
    int16_t pcm[2048]{};
    int frames = song->render(pcm, 512);
    assert(frames == 512);
    assert(std::any_of(pcm, pcm + 1024, [](int16_t v){return v != 0;}));
    assert(song->snapshot().time > 0);
    assert(song->seek(0) == 0);
    song->mute(0, true);
    song->mute(1, true);
    song->mute(2, true);
    song->mute(3, true);
    assert(song->render(pcm, 512) == 512);
    assert(std::all_of(pcm, pcm + 1024, [](int16_t v){return v == 0;}));
    std::mt19937 random(191);
    for (unsigned i = 0; i < 10000; ++i) {
      auto mutant = data;
      mutant[random() % mutant.size()] = random() & 255;
      if (hively::validate(mutant.data(), mutant.size()).format == Format::Invalid) continue;
      auto* t = hvl_ParseTune(mutant.data(), mutant.size(), 44100, 2);
      if (!t) continue;
      for (int j = 0; j < 20; ++j) hvl_play_irq(t);
      hvl_DecodeFrame(t, reinterpret_cast<int8*>(pcm), reinterpret_cast<int8*>(pcm + 1), 4);
      hvl_FreeTune(t);
    }
  }
  // MUS: one original isolated note followed by release and score end.
  std::vector<uint8_t> mus = {'M','U','S',26,8,0,16,0,1,0,0,0,0,0,0,0,
                              0x90,0x80|60,100,70,0x80,60,70,0x60};
  auto song = legacy::open(mus.data(), mus.size(), 44100);
  assert(song && song->info.positions == 0 && song->info.sequences[0].second == 1000);
  int16_t pcm[2048]{};
  assert(song->render(pcm, 512) == 512);
  assert(std::any_of(pcm, pcm + 1024, [](int16_t v){return v != 0;}));
  assert(song->seek(500) == 500);
  for (size_t len = 0; len < mus.size(); ++len) assert(!legacy::open(mus.data(), len, 44100));
}
