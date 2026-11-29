#!/usr/bin/env bash
# Smoke test on a running emulator (T3.6.7): install the APK, launch it, and fail if it crashes
# or its process is gone after a few seconds. Catches runtime breakage such as R8 removing or
# repackaging classes, which build and unit tests do not see.
# Usage: android-smoke.sh <apk> <package> [seconds]
set -euo pipefail

apk=$1
pkg=$2
wait_s=${3:-10}

adb install -r "$apk"
adb logcat -c
adb logcat -b crash -c

adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep "$wait_s"

crash=$(adb logcat -d -b crash)
pid=$(adb shell pidof "$pkg" | tr -d '\r' || true)

if [ -n "$crash" ] || [ -z "$pid" ]; then
  echo "::error::$pkg crashed or exited within ${wait_s}s"
  echo "$crash"
  adb logcat -d -t 300 '*:E'
  exit 1
fi
echo "$pkg running (pid $pid) after ${wait_s}s, no crash"
