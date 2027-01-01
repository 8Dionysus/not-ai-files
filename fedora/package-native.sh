#!/usr/bin/env bash
# Experimental native candidate. Never publishes or installs.
set -euo pipefail
umask 077
base="$(cd "$(dirname "$0")" && pwd)"
cd "$base"
prior="$(realpath "${1:?published Fedora 0.4.0 archive required}")"
out="$(realpath -m "${2:-dist-native}")"
expected=41a131c06580bbb756785ff3a638425e4e6ca122125bf566fa444b969c3f75db
[[ "$(sha256sum "$prior" | cut -d' ' -f1)" == "$expected" ]] || { echo "Unexpected 0.4.0 archive" >&2; exit 1; }
target="$(realpath -m "${CARGO_TARGET_DIR:-target}")"
export CARGO_TARGET_DIR="$target"
sep=$'\x1f'
export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo-home${sep}--remap-path-prefix=$HOME=/build-home${sep}--remap-path-prefix=$base=/source/files${sep}--remap-path-prefix=$target=/build-target"
cargo build --locked --offline --release --bin gtk_native
stage="$(mktemp -d)";trap 'rm -rf -- "$stage"' EXIT
name=notAI-Files-Fedora-0.5.0-native-preview;pkg="$stage/$name";mkdir "$pkg";mkdir -p "$out"
install -m755 "$target/release/gtk_native" "$pkg/notai-files-gtk-native"
strip --strip-unneeded "$pkg/notai-files-gtk-native"
# Preserve the CLI entrypoint through one ELF, avoiding a duplicate Rust core.
install -m755 launch-native "$pkg/notai-files"
install -m755 launch-native "$pkg/launch"
install -m644 README-native.md "$pkg/README.md"
install -m644 notai-files.svg "$pkg/notai-files.svg"
for f in abyss-provenance-core libabyss_provenance_core.so PROVENANCE-CORE-RECEIPT.json PROVENANCE-CORE.md;do tar -xOf "$prior" "notAI-Files-Fedora-0.4.0/$f" >"$pkg/$f";done
chmod 755 "$pkg/abyss-provenance-core" "$pkg/libabyss_provenance_core.so"
(cd "$pkg";printf '%s\n' 'cabd9b7dc7b3760a93cb26ae91a4c6ae1fff33854e5c57cb04855f3f134844fe  abyss-provenance-core' '182c97c89aec42611ed28888998eee6b264986fd340672a483de0a201917b310  libabyss_provenance_core.so' | sha256sum -c)
# Public-safe source path and executable dependency sanity; no real user state.
if strings "$pkg/notai-files-gtk-native" | grep -F -e "$HOME/" -e "$base/";then echo "Private build path detected" >&2;exit 1;fi
ldd "$pkg/notai-files-gtk-native" | grep -q 'libgtk-4.so.1'
if ldd "$pkg/notai-files-gtk-native" | grep -qi 'libpython\|not found';then echo "Unexpected runtime dependency" >&2;exit 1;fi
archive="$out/$name-x86_64.tar.gz"
tar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner -C "$stage" -czf "$archive" "$name"
(cd "$out";sha256sum "$(basename "$archive")" >"$(basename "$archive").SHA256SUMS")
printf '%s\n' "$archive"
