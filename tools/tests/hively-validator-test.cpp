#include "../../renderer/src/main/cpp/hively/hively-validator.h"

#include <cassert>
#include <random>
#include <vector>

using hively::Format;

std::vector<uint8_t> fixture(bool hvl, bool instrument = false) {
  const unsigned header = hvl ? 16 : 14;
  std::vector<uint8_t> bytes(header + 8, 0);
  bytes[0] = hvl ? 'H' : 'T';
  bytes[1] = hvl ? 'V' : 'H';
  bytes[2] = hvl ? 'L' : 'X';
  bytes[6] = instrument ? 0 : 128;
  bytes[7] = 1;
  bytes[10] = instrument ? 1 : 64;
  if (instrument) {
    bytes[12] = 1;
    if (hvl) {
      bytes.insert(bytes.end(), {12, 1, 0, 0, 0});
    } else {
      bytes.insert(bytes.end(), {12 << 2, 16, 0});
    }
    std::vector<uint8_t> ins(22, 0);
    ins[0] = 64;
    ins[1] = 4;
    ins[2] = 1;
    ins[3] = 64;
    ins[6] = 100;
    ins[5] = 32;
    ins[21] = 1;
    bytes.insert(bytes.end(), ins.begin(), ins.end());
    if (hvl) {
      bytes.insert(bytes.end(), {0, 1, 12, 0, 0});
    } else {
      bytes.insert(bytes.end(), {0, 128 | 12, 0, 0});
    }
  }
  bytes[5] = bytes.size();
  bytes.push_back('T');
  bytes.push_back(0);
  if (instrument) bytes.insert(bytes.end(), {'I', 0});
  return bytes;
}

int main() {
  for (bool hvl : {false, true}) {
    auto valid = fixture(hvl);
    auto result = hively::validate(valid.data(), valid.size());
    assert(result.format == (hvl ? Format::Hvl : Format::Ahx));
    assert(result.channels == 4 && result.rows == 64 && result.positions == 1);
    for (size_t length = 0; length < valid.size(); ++length) {
      assert(hively::validate(valid.data(), length).format == Format::Invalid);
    }
    auto corrupt = valid;
    corrupt[5] = 255;
    assert(hively::validate(corrupt.data(), corrupt.size()).format == Format::Invalid);
    corrupt = valid;
    corrupt[7] = 0;
    assert(hively::validate(corrupt.data(), corrupt.size()).format == Format::Invalid);
    corrupt = valid;
    corrupt[hvl ? 16 : 14] = 255;
    assert(hively::validate(corrupt.data(), corrupt.size()).format == Format::Invalid);
    const auto withInstrument = fixture(hvl, true);
    assert(hively::validate(withInstrument.data(), withInstrument.size()).instruments == 1);
    std::mt19937 random(2026);
    for (unsigned i = 0; i < 100000; ++i) {
      corrupt = i % 2 ? valid : withInstrument;
      corrupt[random() % corrupt.size()] = random() & 255;
      corrupt.resize(random() % (corrupt.size() + 1));
      (void)hively::validate(corrupt.data(), corrupt.size());
    }
  }
  return 0;
}
