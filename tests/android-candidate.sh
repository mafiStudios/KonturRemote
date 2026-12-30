#!/usr/bin/env bash
set -euo pipefail
sdk_tools="$ANDROID_HOME/cmdline-tools/latest/bin"
abi=x86_64
tag=default
if [ "$ANDROID_API" -ge 36 ]; then tag=google_apis; fi
image_api="$ANDROID_API"
image="system-images;android-$image_api;$tag;$abi"
"$sdk_tools/sdkmanager" "platform-tools" "emulator" "build-tools;35.0.0" "$image"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_USER_HOME="$RUNNER_TEMP/kontur-android-$ANDROID_API"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
sudo chmod a+rw /dev/kvm
printf 'no\n' | "$sdk_tools/avdmanager" create avd --force --name kontur-demo --package "$image" --device pixel_2 --path "$ANDROID_AVD_HOME/kontur-demo.avd"
"$ANDROID_HOME/emulator/emulator" -avd kontur-demo -no-window -no-snapshot -no-boot-anim -no-audio -gpu swiftshader_indirect -memory 2048 > "$RUNNER_TEMP/kontur-emulator.log" 2>&1 &
emulator_pid=$!
cleanup() {
  adb emu kill || true
  wait "$emulator_pid" || true
  "$sdk_tools/avdmanager" delete avd --name kontur-demo || true
}
trap cleanup EXIT
timeout 240 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do kill -0 "$1" || exit 1; sleep 2; done' _ "$emulator_pid" || { tail -100 "$RUNNER_TEMP/kontur-emulator.log"; exit 1; }
actual_api=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
echo "Emulator: $image, API $actual_api"
test "$actual_api" = "$ANDROID_API"
sha256sum -c "$RUNNER_TEMP/candidate.sha256"
candidate="${CANDIDATE_APK:-app/build/outputs/apk/debug/app-debug.apk}"
if [ "${PRESET_MENU_ONLY:-0}" = 1 ]; then
  timeout 120 adb install --no-streaming "$candidate"
  python3 tests/android-first-theme.py
  if [ "${TEST_LINKS:-0}" = 1 ]; then
    python3 -u tests/android-link.py
  else
    python3 -u tests/android-preset-menu.py
  fi
  exit 0
fi
if [ "$ANDROID_API" = 35 ]; then
  timeout 120 adb install --no-streaming previous/app/build/outputs/apk/debug/app-debug.apk
  python3 tests/android-upgrade.py seed
fi
timeout 120 adb install -r --no-streaming "$candidate"
if [ "$ANDROID_API" = 35 ]; then
  python3 tests/android-upgrade.py verify
else
  python3 tests/android-first-theme.py
fi
if [ "$ANDROID_API" = 36 ]; then
  python3 tests/android-cancel-smoke.py
else
  python3 tests/android-compat-smoke.py "$RUNNER_TEMP/kontur-compat-ui/$ANDROID_API"
fi
if [ "$ANDROID_API" = 35 ]; then
  python3 tests/android-compat-smoke.py "$RUNNER_TEMP/kontur-compat-ui/landscape" --landscape
fi
if [ "$ANDROID_API" = 36 ]; then
  adb shell am compat enable RESTRICT_LOCAL_NETWORK local.kontur.remote
  adb reboot
  timeout 240 bash -c 'adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 2; done'
  python3 tests/android-cancel-smoke.py --restricted
fi
