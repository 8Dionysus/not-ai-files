#!/usr/bin/env bash
set -euo pipefail
base="$(cd "$(dirname "$0")/.." && pwd)"
platform="${1:?Usage: build-release.sh android|fedora [OUTPUT_DIRECTORY]}"
out="$(realpath -m "${2:-$base/dist}")"
mkdir -p "$out"
case "$platform" in
android)
  : "${ANDROID_HOME:?Set Android SDK 37.2 root}"
  : "${POLKA_SIGNING_PROPERTIES:?Set path to the existing local signing properties; never store in repository}"
  [[ -r "$POLKA_SIGNING_PROPERTIES" && -r "$(dirname "$POLKA_SIGNING_PROPERTIES")/polka.p12" ]] || { echo "Missing signing materials" >&2;exit 1; }
  # Refuse any sign material inside this repository.
  keyreal="$(realpath "$POLKA_SIGNING_PROPERTIES")"
  [[ "$keyreal" != "$base/"* ]] || { echo "Signing properties must be external" >&2;exit 1; }
  v="$(python3 "$base/scripts/versions.py" android)"
  "${GRADLE:-gradle}" -p "$base/android/телефон" --console=plain ${GRADLE_OFFLINE:+--offline} -Pabi=arm64-v8a assembleRelease
  apk="$base/android/телефон/build/outputs/apk/release/телефон-release.apk"
  if [[ ! -f "$apk" ]]; then
    mapfile -t candidates < <(find "$base/android/телефон/build/outputs/apk/release" -maxdepth 1 -name '*release.apk' -type f)
    [[ ${#candidates[@]} == 1 ]] || { echo "Expected exactly one signed APK" >&2;exit 1; }
    apk="${candidates[0]}"
  fi
  "$base/scripts/verify-release.sh" android "$apk"
  cp "$apk" "$out/notAI-Files-$v-arm64.apk"
  ;;
fedora)
  core="${PROVENANCE_CORE_SOURCE:-${PROVENANCE_CORE_ARCHIVE:?Set pinned core archive or PROVENANCE_CORE_SOURCE}}"
  v="$(python3 "$base/scripts/versions.py" fedora)"
  "$base/fedora/package.sh" "$core" "$out"
  "$base/scripts/verify-release.sh" fedora "$out/notAI-Files-Fedora-$v-x86_64.tar.gz"
  ;;
*) echo "Unknown platform" >&2;exit 2;;
esac
cd "$out"
# One complete checksum set for releasable assets only.
shopt -s nullglob
assets=(notAI-Files-*-arm64.apk notAI-Files-Fedora-*-x86_64.tar.gz)
( sha256sum "${assets[@]}" ) > SHA256SUMS.tmp
mv SHA256SUMS.tmp SHA256SUMS
