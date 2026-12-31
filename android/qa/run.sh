#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set Android build SDK}"
: "${QA_AVD_CONFIG:?Set path to a compatible Android 35 x86_64 AVD config.ini}"
: "${QA_EMULATOR_SDK_ROOT:?Set SDK root containing emulator and platform-tools}"
if [[ "${SKIP_BUILD:-0}" != 1 ]]; then
  "${GRADLE:-gradle}" -p телефон --max-workers=2 --console=plain ${GRADLE_OFFLINE:+--offline} -Pabi=x86_64 assembleDebug
fi
# Dedicated emulator, no physical phone commands.
if ss -ltn | grep -Eq ':(5576|5577)\s'; then echo 'port occupied' >&2;exit 1;fi
export ANDROID_AVD_HOME="$(mktemp -d)"
export ANDROID_SDK_ROOT="$QA_EMULATOR_SDK_ROOT"
export ANDROID_HOME="$ANDROID_SDK_ROOT"
avd="$ANDROID_AVD_HOME/ArtifactIconQA.avd";mkdir "$avd"
cp "$QA_AVD_CONFIG" "$avd/config.ini"
sed -i 's/PolkaLocalQA/ArtifactIconQA/g;s/hw.ramSize = 2048/hw.ramSize = 1536/' "$avd/config.ini"
printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-35\n' "$avd" > "$ANDROID_AVD_HOME/ArtifactIconQA.ini"
"$ANDROID_SDK_ROOT/emulator/emulator" -avd ArtifactIconQA -port 5576 -no-window -no-audio -no-metrics -gpu swangle_indirect -memory 1500 -cores 2 -no-snapshot >qa/emulator.log 2>&1 &
epid=$!
trap 'kill "$epid" 2>/dev/null || true; wait "$epid" || true; rm -rf "$ANDROID_AVD_HOME"' EXIT
export POLKA_TEST_ADB="$ANDROID_SDK_ROOT/platform-tools/adb"
"$POLKA_TEST_ADB" -s emulator-5576 wait-for-device
python qa/artifact-ui.py
