#!/bin/sh
set -eu
base=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
data="${XDG_DATA_HOME:-$HOME/.local/share}"
dest="$data/notai-files-app/0.3.0"
mkdir -p "$dest" "$data/applications" "$data/icons/hicolor/scalable/apps"
for f in notai-files notai-files-gtk launch artifact_presentation.py provenance_native.py abyss-provenance-core libabyss_provenance_core.so; do install -m755 "$base/$f" "$dest/$f"; done
install -m644 "$base/notai-files.svg" "$data/icons/hicolor/scalable/apps/notai-files.svg"
python3 - "$base/notai-files.desktop" "$data/applications/notai-files.desktop" "$dest/launch" <<'PY'
import sys,pathlib
src,dst,exe=sys.argv[1:]
assert not any(c in exe for c in '\n\r"')
pathlib.Path(dst).write_text(pathlib.Path(src).read_text().replace("Exec=notai-files-launch",f'Exec="{exe}"'))
PY
printf 'Installed local launcher: %s\n' "$data/applications/notai-files.desktop"
