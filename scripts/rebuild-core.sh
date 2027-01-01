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
# Remap owner/toolchain paths out of all Rust diagnostics and panic strings.
(
    cd "$temp/src"
    export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo-home"$'\x1f'"--remap-path-prefix=$HOME=/build-home"$'\x1f'"--remap-path-prefix=$PWD=/source/provenance"$'\x1f'"--remap-path-prefix=$temp/target=/build-target"
    CARGO_TARGET_DIR="$temp/target" cargo build --release --locked ${CARGO_OFFLINE:+--offline}
)
(
  cd "$temp/target/release"
  printf '%s\n' 'cabd9b7dc7b3760a93cb26ae91a4c6ae1fff33854e5c57cb04855f3f134844fe  abyss-provenance-core' '182c97c89aec42611ed28888998eee6b264986fd340672a483de0a201917b310  libabyss_provenance_core.so' | sha256sum -c -
)
mkdir -p "$out"
install -m755 "$temp/target/release/abyss-provenance-core" "$temp/target/release/libabyss_provenance_core.so" "$out/"
install -m644 "$temp/src/README.md" "$out/PROVENANCE-CORE.md"
