#!/usr/bin/env bash
# Smoke check of the shrunk release on a CI emulator (instrumented.yml): the minifiedTest APK, which is the release
# exactly as R8 leaves it, signed with the debug key. No test code is in it or runs against it (plan 2026-12-07, PR 1).
# It is installed, MainActivity is launched, and the check passes only when the app's process is alive, its log has no
# FATAL EXCEPTION, and first run's title is on screen. The log, the launch and the window's text are kept beside the
# test reports.
set -u
out=android/build/reports/androidTests/smoke
apk=android/build/outputs/apk/minifiedTest/android-minifiedTest.apk
# minifiedTest's own package (build.gradle.kts); MainActivity keeps the release's class name.
pkg=com.hazia.medicall.minified
activity=com.hazia.medicall.MainActivity
title="Welcome to MedicAll"
mkdir -p "$out"

adb install -r "$apk" > "$out/install.txt" 2>&1 || { cat "$out/install.txt"; echo "SMOKE FAIL: the shrunk release did not install"; exit 1; }
adb logcat -c || true
adb logcat -v time > "$out/logcat.txt" 2>&1 &
logcat=$!

adb shell am start -W -n "$pkg/$activity" > "$out/am-start.txt" 2>&1
cat "$out/am-start.txt"

# First run, drawn once the device is built on its background thread: up to 30 seconds.
seen=0
for _ in $(seq 1 15); do
  sleep 2
  adb shell uiautomator dump /sdcard/smoke-window.xml > /dev/null 2>&1 && adb shell cat /sdcard/smoke-window.xml > "$out/window.xml" 2>/dev/null
  if grep -q "$title" "$out/window.xml" 2>/dev/null; then seen=1; break; fi
done
pid=$(adb shell pidof "$pkg" | tr -d '\r')
sleep 2
kill "$logcat" 2>/dev/null || true

status=0
if ! grep -q "Status: ok" "$out/am-start.txt"; then echo "SMOKE FAIL: am start did not report Status: ok"; status=1; fi
if [ -z "$pid" ]; then echo "SMOKE FAIL: the app's process is not running"; status=1; fi
if grep -A3 "FATAL EXCEPTION" "$out/logcat.txt" | grep -q "Process: $pkg"; then
  echo "SMOKE FAIL: the app crashed:"
  grep -A20 "FATAL EXCEPTION" "$out/logcat.txt" | head -40
  status=1
fi
if [ "$seen" -ne 1 ]; then echo "SMOKE FAIL: first run (\"$title\") never showed"; status=1; fi
[ "$status" -eq 0 ] && echo "SMOKE OK: the shrunk release installed, launched (pid $pid) and showed first run, with no crash"
exit "$status"
