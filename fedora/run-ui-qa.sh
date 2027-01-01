#!/usr/bin/env bash
# Validate the exact portable archive on an isolated mapped Wayland display.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
archive="$(realpath "${1:?Usage: run-ui-qa.sh VERIFIED_FEDORA_ARCHIVE}")"
version="$(python3 "$here/../scripts/versions.py" fedora)"
python3 "$here/../scripts/verify-fedora.py" "$archive" "$version"
qa="$(mktemp -d)";chmod 700 "$qa"
cleanup() {
    # Portal daemons may briefly hold a FUSE mount in their own temp runtime.
    # Never descend into a separate filesystem.
    rm -rf --one-file-system -- "$qa" || true
}
trap cleanup EXIT
mkdir -m700 "$qa/run" "$qa/home"
tar -xzf "$archive" -C "$qa"
pkg="$qa/notAI-Files-Fedora-$version"
cp "$here"/test_artifact_presentation.py "$here"/test_photo_preview.py "$here"/test_gtk_presentation.py "$here"/test_gtk_workflow.py "$pkg"
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS \
    HOME="$qa/home" XDG_CONFIG_HOME="$qa/home/config" XDG_DATA_HOME="$qa/home/data" \
    XDG_CACHE_HOME="$qa/home/cache" XDG_RUNTIME_DIR="$qa/run" GIO_USE_VFS=local \
    GSETTINGS_BACKEND=memory GTK_A11Y=none NO_AT_BRIDGE=1 GTK_USE_PORTAL=0 \
    NOTAI_FILES_GTK_QA=1 NOTAI_FILES_CORE="$pkg/notai-files" \
    NOTAI_FILES_PROVENANCE_LIB="$pkg/libabyss_provenance_core.so" \
    NOTAI_FILES_PROVENANCE_CLI="$pkg/abyss-provenance-core" \
    dbus-run-session -- bash -ec '
    cd "$1"
    mutter --headless --wayland --no-x11 --virtual-monitor 1024x768 --wayland-display notai-qa >"$XDG_RUNTIME_DIR/mutter.log" 2>&1 & m=$!
    trap "kill $m 2>/dev/null || true; wait $m 2>/dev/null || true" EXIT
    for i in {1..40}; do [[ -S "$XDG_RUNTIME_DIR/notai-qa" ]] && break; sleep .25; done
    [[ -S "$XDG_RUNTIME_DIR/notai-qa" ]] || { cat "$XDG_RUNTIME_DIR/mutter.log"; exit 1; }
    export WAYLAND_DISPLAY=notai-qa GDK_BACKEND=wayland
    /usr/bin/python3 -m unittest -v test_artifact_presentation.py test_photo_preview.py
    /usr/bin/python3 test_gtk_presentation.py
    /usr/bin/python3 test_gtk_workflow.py
    ' bash "$pkg"
