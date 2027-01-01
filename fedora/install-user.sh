#!/bin/sh
set -eu
base=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
data="${XDG_DATA_HOME:-$HOME/.local/share}"
version=$("$base/notai-files-gtk" --version)
printf '%s' "$version" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || exit 1
dest="$data/notai-files-app/$version"
# Desktop Entry Exec escaping; refuse unsafe control characters / field codes.
case "$dest" in *'"'*|*'\'*|*'%'*|*'
'*) printf '%s\n' 'Unsafe installation path' >&2;exit 1;;esac
mkdir -p "$dest" "$data/applications" "$data/icons/hicolor/scalable/apps"
for f in notai-files notai-files-gtk launch abyss-provenance-core libabyss_provenance_core.so; do install -m755 "$base/$f" "$dest/$f"; done
install -m644 "$base/notai-files.svg" "$data/icons/hicolor/scalable/apps/notai-files.svg"
escaped=$(printf '%s' "$dest/launch" | sed 's/[&|]/\\&/g')
sed "s|^Exec=notai-files-launch$|Exec=\"$escaped\"|" "$base/notai-files.desktop" > "$data/applications/notai-files.desktop.tmp"
mv "$data/applications/notai-files.desktop.tmp" "$data/applications/notai-files.desktop"
printf 'Installed local launcher: %s\n' "$data/applications/notai-files.desktop"
