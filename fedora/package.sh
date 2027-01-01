#!/usr/bin/env bash
# Produce a path-scrubbed Fedora archive with exact source and ABI pins.
set -euo pipefail
base="$(cd "$(dirname "$0")" && pwd)"
cd "$base"
core_input="$(realpath "${1:?Usage: package.sh CORE-0.2.0-ARCHIVE_OR_PINNED_SOURCE_DIR [OUTPUT_DIRECTORY]}")"
out="$(realpath -m "${2:-dist}")"
expected=18d1c069784deac49107bbe5f0f2c9687b00bcf7f77240f73cba5d72422fd0a8
stage="$(mktemp -d)";trap 'rm -rf "$stage"' EXIT
if [[ -d "$core_input" ]]; then
    actual=""
    core_source="$core_input"
else
    actual="$(sha256sum "$core_input" | cut -d' ' -f1)"
    [[ "$actual" == "$expected" ]] || { echo "Unexpected native core archive digest" >&2; exit 1; }
    core_source="$stage/core-source"
    mkdir -p "$core_source"
    # Do not extract arbitrary archive paths or copy historic binary assets.
    while read -r _ file; do
        mkdir -p "$core_source/$(dirname "$file")"
        tar -xOf "$core_input" "./$file" > "$core_source/$file"
    done < "$base/../scripts/provenance-core-0.2.0-source.sha256"
fi
target="$(realpath -m "${CARGO_TARGET_DIR:-target}")"
export CARGO_TARGET_DIR="$target"
export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo-home"$'\x1f'"--remap-path-prefix=$HOME=/build-home"$'\x1f'"--remap-path-prefix=$base=/source/files"$'\x1f'"--remap-path-prefix=$target=/build-target"
cargo build --release --locked ${CARGO_OFFLINE:+--offline}
version="$(python3 -c 'import tomllib; print(tomllib.load(open("Cargo.toml","rb"))["package"]["version"])')"
mkdir -p "$out"
pkg="$stage/notAI-Files-Fedora-$version";mkdir "$pkg"
for f in notai-files-gtk launch artifact_presentation.py provenance_native.py install-user.sh notai-files.desktop notai-files.svg README.md;do cp "$f" "$pkg/$f";done
install -m755 "$target/release/notai-files" "$pkg/notai-files"
"$base/../scripts/rebuild-core.sh" "$core_source" "$pkg"
python3 - "$pkg" "$actual" <<'PYEOF'
import hashlib,json,pathlib,sys
p=pathlib.Path(sys.argv[1]);names=["abyss-provenance-core","libabyss_provenance_core.so"]
receipt={"core":"abyss-provenance-core","version":"0.2.0","source_revision":"c6d4df5071b1fce8d946e894e26c16bb3c1906d0","source_archive_sha256":sys.argv[2] or None,"abi":1,"mode":"source-rebuild-remapped","sha256":{n:hashlib.sha256((p/n).read_bytes()).hexdigest() for n in names}}
(p/"PROVENANCE-CORE-RECEIPT.json").write_text(json.dumps(receipt,indent=2)+"\n")
PYEOF
# Self-contained package smoke, no installed state or registry.
(
  cd "$pkg"
  env -u NOTAI_FILES_PROVENANCE_LIB -u NOTAI_FILES_PROVENANCE_CLI PYTHONDONTWRITEBYTECODE=1 /usr/bin/python3 -c 'from provenance_native import presentation; from pathlib import Path; import tempfile; t=tempfile.TemporaryDirectory(); p=Path(t.name)/"fixture.html"; p.write_text("<head><meta name=\"abyss:version\" content=\"1.2\"></head>"); assert presentation(p)["fields"]["version"]=="1.2"'
)
archive="$out/notAI-Files-Fedora-$version-x86_64.tar.gz"
tar --sort=name --mtime=@${SOURCE_DATE_EPOCH:-0} --owner=0 --group=0 --numeric-owner -C "$stage" -czf "$archive" "notAI-Files-Fedora-$version"
python3 -E "$base/../scripts/verify-fedora.py" "$archive" "$version"
printf '%s\n' "$archive"
