#include "../../renderer/src/main/cpp/flac-export.h"
#include <cstdio>

int main(int argc, char** argv) {
  if (argc != 3) return 2;
  FILE* input = std::fopen(argv[1], "rb");
  FILE* output = std::fopen(argv[2], "wb");
  const bool result = drakflac::encode(input, output);
  if (input) std::fclose(input);
  if (output) std::fclose(output);
  return result ? 0 : 1;
}
