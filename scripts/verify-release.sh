#!/usr/bin/env bash
# Validate shipped artifacts using public signer fingerprint and a bounded archive checker.
set -euo pipefail
base="$(cd "$(dirname "$0")/.." && pwd)"
platform="${1:?Usage: verify-release.sh android|fedora PATH}"
file="$(realpath "${2:?Artifact path}")"
case "$platform" in
android)
  tools="${ANDROID_BUILD_TOOLS:-${ANDROID_HOME:?Set ANDROID_HOME or ANDROID_BUILD_TOOLS}/build-tools/37.0.0}"
  if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
  v="$(python3 "$base/scripts/versions.py" android)"
  code="$(python3 "$base/scripts/versions.py" android-code)"
  pkg="$(python3 "$base/scripts/versions.py" android-package)"
  signer="$("$tools/apksigner" verify --verbose --print-certs "$file")"
  expected=d5a5dd7bacaa48c763737da226862d3d21d110a9d226c91522eeccb4dd0607b1
  grep -Fq "certificate SHA-256 digest: $expected" <<<"$signer" || { echo "Signing identity mismatch" >&2; exit 1; }
  grep -Fq 'Number of signers: 1' <<<"$signer"
  badging="$("$tools/aapt2" dump badging "$file")"
  grep -Fq "package: name='$pkg' versionCode='$code' versionName='$v'" <<<"$badging"
  grep -Fq "sdkVersion:'34'" <<<"$badging" || grep -Fq "minSdkVersion:'34'" <<<"$badging"
  if grep -Fq "name='android.permission.INTERNET'" <<<"$badging"; then echo "Unexpected INTERNET permission" >&2; exit 1;fi
  python3 - "$file" <<'PYAPK'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
 assert z.testzip() is None
 abis={n.split('/')[1] for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')}
 assert abis=={'arm64-v8a'},abis
 print('APK: CRC and arm64 native ABI verified')
PYAPK
  printf 'APK %s/%s; existing signer and offline permissions verified.\n' "$v" "$code"
  ;;
fedora)
  python3 -E "$base/scripts/verify-fedora.py" "$file" "$(python3 "$base/scripts/versions.py" fedora)"
  ;;
*) echo "Unknown platform" >&2;exit 2;;
esac
sha256sum "$file"
