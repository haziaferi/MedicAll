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

# First run, drawn once the device is built on its background thread (key store, sealed settings file). On a freshly
# booted API 36 emulator that build was still running after 70 s, twice (#32, run 47877757442), with no error logged:
# the wait is up to 120 s and the time taken is printed, so a slow build is measured, not guessed at.
seen=0
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 120 ]; do
  sleep 2
  adb shell uiautomator dump /sdcard/smoke-window.xml > /dev/null 2>&1 && adb shell cat /sdcard/smoke-window.xml > "$out/window.xml" 2>/dev/null
  if grep -q "$title" "$out/window.xml" 2>/dev/null; then seen=1; break; fi
done
echo "First run showed: $([ "$seen" -eq 1 ] && echo yes || echo no), after $(( $(date +%s) - start )) s"
pid=$(adb shell pidof "$pkg" | tr -d '\r')
if [ "$seen" -ne 1 ]; then
  # What the window held when the wait gave up, and where every thread of the app stood (google_apis images allow root).
  echo "On screen: $(grep -oE '(text|content-desc)="[^"]+"' "$out/window.xml" 2>/dev/null | tr '\n' ' ')"
  # FLAG_SECURE stays on until the device is built and bound with the lock off (MainActivity): still SECURE means the
  # app never got that far; a cleared flag with first run in the screenshot means only the window dump missed it.
  adb exec-out screencap -p > "$out/screen.png" 2>/dev/null
  adb shell dumpsys window windows > "$out/windows.txt" 2>&1
  echo "The app's window: $(grep -A8 "$pkg/$activity" "$out/windows.txt" | grep -m2 -oE 'fl=[^ ]+.*|mViewVisibility=[^ ]+' | tr '\n' ' ')"
  adb shell dumpsys activity top > "$out/activity-top.txt" 2>&1
  # MainActivity.dump: boot, gate and first-run state by name, since all three waits draw the same ground.
  grep -E "MedicAll (start|gate):" "$out/activity-top.txt" | sed 's/^ *//'
  if [ -n "$pid" ]; then
    adb root > /dev/null 2>&1; sleep 3
    adb shell debuggerd -j "$pid" > "$out/stacks.txt" 2>&1
    echo "The app's main and device-building threads (all threads in smoke/stacks.txt):"
    grep -E '^"|^  at ' "$out/stacks.txt" | grep -B1 -A12 -E '^"(main|DefaultDispatcher)' | head -80
  fi
fi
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
