#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
dir="$(mktemp -d)"
trap 'rm -rf "$dir"' EXIT
src=renderer/src/main/cpp
flags=(-g -O1 -fsanitize=address,undefined -fno-omit-frame-pointer)
cc -std=c11 "${flags[@]}" -c "$src/hively/upstream/hvl_replay.c" -o "$dir/replay.o"
cc -std=c11 "${flags[@]}" -c "$src/hively/upstream/hvl_tables.c" -o "$dir/tables.o"
g++ -std=c++17 "${flags[@]}" tools/tests/legacy-replay-test.cpp "$src/legacy-replay.cpp"   "$src/hively/hively-validator.cpp" "$dir/replay.o" "$dir/tables.o" -lm -o "$dir/test"
# LeakSanitizer is not supported under some sandbox supervisors.
ASAN_OPTIONS="${ASAN_OPTIONS:-detect_leaks=0}" UBSAN_OPTIONS=halt_on_error=1 "$dir/test"
