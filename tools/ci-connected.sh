#!/usr/bin/env bash
# The instrumented suite on a CI emulator (instrumented.yml), with the device's log kept beside the test reports.
# A run that hangs stops after 12 minutes (the suite takes about 3), so the job fails with the log instead of being
# cancelled at its 30 with nothing to read.
set -u
mkdir -p android/build/reports/androidTests
adb logcat -c || true
adb logcat -v time > android/build/reports/androidTests/logcat.txt 2>&1 &
logcat=$!
timeout 12m ./gradlew :android:connectedMinifiedTestAndroidTest
status=$?
[ "$status" -eq 124 ] && echo "connectedMinifiedTestAndroidTest timed out after 12 minutes"
# What the instrumentation and the app's process were doing when the run ended.
adb shell dumpsys activity processes > android/build/reports/androidTests/processes.txt 2>&1 || true
kill "$logcat" 2>/dev/null || true
exit "$status"
