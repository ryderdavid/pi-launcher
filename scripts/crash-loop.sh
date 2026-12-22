#!/bin/bash
# Crashes the dev build for real, as the home app, and shows what the owner would see:
#   scripts/crash-loop.sh [emulator|a35]
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/device.sh; pick_device "${1:-emulator}"
app=com.ryderdavid.pilauncher.dev
top() { adb shell dumpsys activity activities | grep -m1 topResumed | grep -oE '[A-Za-z.]+/[A-Za-z.]+' | sed 's/.*\.//'; }
before=$(adb shell cmd role get-role-holders android.app.role.HOME | tr -d '\r')
trap '[ -n "$before" ] && adb shell cmd role add-role-holder android.app.role.HOME "$before" >/dev/null' EXIT
adb shell cmd role add-role-holder android.app.role.HOME $app
adb shell am force-stop $app; adb shell input keyevent KEYCODE_HOME; sleep 12
for i in 1 2 3; do
  adb shell am crash $app; sleep 3
  echo "after crash $i: $(top)"
done
[ "$(top)" = SafeActivity ] || { echo "FAIL: safe mode did not open"; exit 1; }
adb shell uiautomator dump /sdcard/u.xml >/dev/null
at=$(adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -i 'text="Try again"' | grep -oE '\[[0-9]+,[0-9]+\]' | tr -d '[]' | tr ',\n' '  ')
adb shell rm -f /sdcard/u.xml
read -r x1 y1 x2 y2 <<<"$at"
adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); sleep 3
echo "after Try again: $(top)"
[ "$(top)" = MainActivity ] && echo "ok: safe mode after three crashes, and back"
