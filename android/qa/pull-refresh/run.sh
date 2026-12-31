#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
root="$PWD"
: "${ANDROID_HOME:?Set Android build SDK}"
: "${QA_AVD_CONFIG:?Set path to an Android 35 x86_64 AVD config.ini}"
: "${QA_EMULATOR_SDK_ROOT:?Set SDK root containing emulator and platform-tools}"
sdk="$QA_EMULATOR_SDK_ROOT"
adb="$sdk/platform-tools/adb"
serial=emulator-5578
# Do not overwrite a production/debug manifest in the user's source checkout.
work="$(mktemp -d)"
cleanup_work() { rm -rf "$work"; }
trap cleanup_work EXIT
tar --exclude=.git --exclude=build --exclude=.gradle --exclude=.kotlin --exclude=local.properties --exclude='.мастерская' --exclude=evidence --exclude='*.apk' --exclude='*.p12' --exclude='*.key' --exclude='*.pem' --exclude='*.jks' --exclude='*.env' -cf - телефон qa | tar -xf - -C "$work"
cd "$work"
mkdir -p телефон/src/debug/kotlin qa/pull-refresh/evidence
# Only transient synthetic harness; the resulting APK is QA-only, never delivered.
cp qa/pull-refresh/Harness.kt телефон/src/debug/kotlin/
cp qa/pull-refresh/AndroidManifest.xml телефон/src/debug/
cleanup() {
  if [ -d "$work" ]; then mkdir -p "$root/qa/pull-refresh/evidence"; cp -a "$work/qa/pull-refresh/evidence/." "$root/qa/pull-refresh/evidence/" || true; fi
  if [[ -n "${epid:-}" ]];then "$adb" -s "$serial" emu kill 2>/dev/null || true;kill "$epid" 2>/dev/null || true;wait "$epid" 2>/dev/null || true;fi
  if [[ -n "${avdhome:-}" ]];then rm -rf "$avdhome";fi
  cleanup_work
}
trap cleanup EXIT
"${GRADLE:-gradle}" -p телефон --max-workers=2 --console=plain ${GRADLE_OFFLINE:+--offline} -Pabi=x86_64 assembleDebug
if "$adb" devices | grep -q "^$serial"; then echo "port occupied";exit 1;fi
export ANDROID_HOME="$sdk"
avdhome="$(mktemp -d)"
export ANDROID_AVD_HOME="$avdhome"
mkdir "$avdhome/PullRefreshQA.avd"
sed 's/PolkaLocalQA/PullRefreshQA/g' "$QA_AVD_CONFIG" > "$avdhome/PullRefreshQA.avd/config.ini"
printf 'avd.ini.encoding=UTF-8\npath=%s/PullRefreshQA.avd\ntarget=android-35\n' "$avdhome" > "$avdhome/PullRefreshQA.ini"
"$sdk/emulator/emulator" -avd PullRefreshQA -port 5578 -no-window -no-audio -no-metrics -no-snapshot -gpu swangle_indirect -memory 1536 -cores 2 >qa/pull-refresh/evidence/emulator.log 2>&1 &
epid=$!
"$adb" -s "$serial" wait-for-device
for i in {1..120}; do
    [[ "$("$adb" -s "$serial" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] && break
    sleep 1
done
"$adb" -s "$serial" shell input keyevent 82
"$adb" -s "$serial" install -r "$(find телефон/build/outputs/apk/debug -maxdepth 1 -name '*.apk' -print -quit)"
"$adb" -s "$serial" shell am start -W -n work.maister.polka.local/.PullRefreshHarness
python qa/pull-refresh/test.py "$adb" "$serial"
"$adb" -s "$serial" logcat -d -b crash >qa/pull-refresh/evidence/crash.log
