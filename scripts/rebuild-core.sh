#!/usr/bin/env bash
# Rebuild pinned native dependency WITHOUT trusting any private source tree contents.
set -euo pipefail
base="$(cd "$(dirname "$0")" && pwd)"
src="$(realpath "${1:?Usage: rebuild-core.sh PINNED_SOURCE_DIRECTORY OUTPUT_DIRECTORY}")"
out="$(realpath -m "${2:?Output directory}")"
temp="$(mktemp -d)";trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/src"
# Hash manifest describes every input to Cargo and support documentation/tests.
while read -r _ file; do
  [[ -f "$src/$file" && ! -L "$src/$file" ]] || { echo "Invalid source file $file" >&2; exit 1; }
  # Reject symlink parents and path escape.
  [[ "$(realpath "$src/$file")" == "$src/$file" ]] || exit 1
  mkdir -p "$temp/src/$(dirname "$file")";cp "$src/$file" "$temp/src/$file"
done < "$base/provenance-core-0.2.0-source.sha256"
(cd "$temp/src" && sha256sum -c "$base/provenance-core-0.2.0-source.sha256")
(cd "$temp/src" && CARGO_TARGET_DIR="$temp/target" cargo build --release --locked ${CARGO_OFFLINE:+--offline})
(
  cd "$temp/target/release"
  printf '%s\n' '756619cb3ef287834c110dc021591a63cfa370a7479ccf8eea14327fa81cb66e  abyss-provenance-core' '46abc7efe15d7d1db0a733302a0209002cc2acba23a69235915e2b4d98c0d71e  libabyss_provenance_core.so' | sha256sum -c -
)
mkdir -p "$out"
install -m755 "$temp/target/release/abyss-provenance-core" "$temp/target/release/libabyss_provenance_core.so" "$out/"
install -m644 "$temp/src/README.md" "$out/PROVENANCE-CORE.md"
