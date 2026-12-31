#!/bin/sh
# Reproducible local Fedora x86_64 archive, pinned native core release.
set -eu
base=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$base"
core_input=$(realpath "${1:?Usage: package.sh CORE-0.2.0-ARCHIVE_OR_PINNED_SOURCE_DIR [OUTPUT_DIRECTORY]}")
out=$(realpath -m "${2:-dist}")
expected=18d1c069784deac49107bbe5f0f2c9687b00bcf7f77240f73cba5d72422fd0a8
if [ -d "$core_input" ]; then
    actual=source-rebuild
else
    actual=$(sha256sum "$core_input" | cut -d' ' -f1)
    [ "$actual" = "$expected" ] || { echo "Unexpected native core archive digest" >&2; exit 1; }
fi
cargo build --release --locked ${CARGO_OFFLINE:+--offline}
version=$(python3 -c 'import tomllib; print(tomllib.load(open("Cargo.toml","rb"))["package"]["version"])')
core_target="${CARGO_TARGET_DIR:-target}/release/notai-files"
mkdir -p "$out"
stage=$(mktemp -d);trap 'rm -rf "$stage"' EXIT
pkg="$stage/notAI-Files-Fedora-$version";mkdir "$pkg"
for f in notai-files-gtk launch artifact_presentation.py provenance_native.py install-user.sh notai-files.desktop notai-files.svg README.md;do cp "$f" "$pkg/$f";done
install -m755 "$core_target" "$pkg/notai-files"
if [ "$actual" = source-rebuild ]; then
    "$base/../scripts/rebuild-core.sh" "$core_input" "$pkg"
else
    tar -xOf "$core_input" ./libabyss_provenance_core.so > "$pkg/libabyss_provenance_core.so"
    tar -xOf "$core_input" ./abyss-provenance-core > "$pkg/abyss-provenance-core"
    tar -xOf "$core_input" ./README.md > "$pkg/PROVENANCE-CORE.md"
fi
chmod 755 "$pkg/abyss-provenance-core" "$pkg/libabyss_provenance_core.so"
python3 - "$pkg" "$actual" <<'PY'
import hashlib,json,pathlib,sys
p=pathlib.Path(sys.argv[1]);name=["abyss-provenance-core","libabyss_provenance_core.so"]
receipt={"core":"abyss-provenance-core","version":"0.2.0","commit":"c6d4df5","archive_sha256":sys.argv[2],"abi":1,"sha256":{n:hashlib.sha256((p/n).read_bytes()).hexdigest() for n in name}}
if sys.argv[2]=="source-rebuild":
    receipt["archive_sha256"]=None
    receipt["source_revision"]="c6d4df5071b1fce8d946e894e26c16bb3c1906d0"
    receipt["mode"]="source-rebuild-exact-binary-match"
(p/"PROVENANCE-CORE-RECEIPT.json").write_text(json.dumps(receipt,indent=2)+"\n")
PY
# Self-contained package smoke, no installed state or registry.
(
  cd "$pkg"
  env -u NOTAI_FILES_PROVENANCE_LIB -u NOTAI_FILES_PROVENANCE_CLI PYTHONDONTWRITEBYTECODE=1 /usr/bin/python3 -c 'from provenance_native import presentation; from pathlib import Path; import tempfile; t=tempfile.TemporaryDirectory(); p=Path(t.name)/"fixture.html"; p.write_text("<head><meta name=\"abyss:version\" content=\"1.2\"></head>"); assert presentation(p)["fields"]["version"]=="1.2"'
)
tar --sort=name --mtime=@${SOURCE_DATE_EPOCH:-0} --owner=0 --group=0 --numeric-owner -C "$stage" -czf "$out/notAI-Files-Fedora-$version-x86_64.tar.gz" "notAI-Files-Fedora-$version"
printf '%s\n' "$out/notAI-Files-Fedora-$version-x86_64.tar.gz"
