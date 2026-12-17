#!/usr/bin/env bash
# The default AGP NDK installation can leave a partial archive after a network failure.
set -euo pipefail
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK not configured}}"
version=$(sed -nE 's/^[[:space:]]*ndkVersion[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' renderer/build.gradle.kts)
test -n "$version"
ndk="$sdk/ndk/$version"
installed() {
  test -f "$ndk/source.properties" &&
    grep -Fq "$version" "$ndk/source.properties" &&
    test -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
}
if installed; then
  exit 0
fi
for attempt in 1 2 3; do
  rm -rf -- "$ndk"
  if timeout 5m "$sdk/cmdline-tools/latest/bin/sdkmanager" --install "ndk;$version" && installed; then
    exit 0
  fi
  echo "::warning::NDK installation attempt $attempt failed"
  if [[ -d "$sdk/.temp" ]]; then
    find "$sdk/.temp" -maxdepth 1 -type d -name 'PackageOperation*' -exec rm -rf -- {} +
  fi
  sleep "$((attempt * 5))"
done
echo "::error::Unable to install Android NDK $version after three attempts."
exit 1
