#!/usr/bin/env bash
# Apply ktlint's safe formatting fixes in the disposable checkout, then strictly
# validate the resulting sources. Use the same preflight for debug and release.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

patch_path="${1:-}"

# Separate Gradle invocations ensure lint never checks the pre-format snapshot.
./gradlew :app:formatKotlin --no-build-cache
git diff --check -- app/src/
if ! git diff --quiet -- app/src/; then
    echo "::notice::Kotlin formatting was corrected automatically; review the formatting patch."
    git diff --stat -- app/src/
    if [[ -n "$patch_path" ]]; then
        git diff --binary -- app/src/ > "$patch_path"
    fi
fi

# Do not suppress real lint errors or non-autocorrectable rules.
./gradlew :app:lintKotlin --build-cache
