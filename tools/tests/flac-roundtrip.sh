#!/usr/bin/env bash
set -euo pipefail
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
g++ -std=c++17 -O2 -Wall -Wextra -Werror tools/tests/flac-export-test.cpp -o "$temp/encode"
python3 - "$temp" <<'PY'
import math, random, struct, sys, wave
from pathlib import Path
root = Path(sys.argv[1])
rng = random.Random(42)
pcm = bytearray()
# Include constant, smooth and unpredictable channels, a partial final block,
# and a frame number that requires multi-byte encoding.
for i in range(4096 * 129 + 117):
    block = i // 4096
    l = 0 if block == 0 else (rng.randint(-32768, 32767) if block == 2 else int(22000 * math.sin(i * .041)))
    r = 32767 if block == 0 else ((i % 65536) - 32768)
    pcm += struct.pack("<hh", l, r)
with wave.open(str(root / "input.wav"), "wb") as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(44100)
    w.writeframes(pcm)
(root / "original.pcm").write_bytes(pcm)
(root / "invalid.wav").write_bytes(b"invalid")
PY
"$temp/encode" "$temp/input.wav" "$temp/output.flac"
if "$temp/encode" "$temp/invalid.wav" "$temp/invalid.flac"; then
  echo "Invalid WAV accepted"
  exit 1
fi
test "$(head -c 4 "$temp/output.flac")" = fLaC
if command -v ffmpeg >/dev/null; then
  ffmpeg -hide_banner -loglevel error -i "$temp/output.flac" -f s16le "$temp/decoded.pcm"
  cmp "$temp/original.pcm" "$temp/decoded.pcm"
else
  echo "FFmpeg unavailable; verified encoder structural and invalid-file checks only."
fi
