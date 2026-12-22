#!/bin/bash
# This project's own emulator, in the Fold 8's shape. It never touches another device.
#   scripts/emulator.sh start | open | cover | half | home | shot <file> | install <apk> | stop
set -euo pipefail
SDK="${ANDROID_HOME:-/Volumes/WorkStore/Development/Android/sdk}"
ADB="$SDK/platform-tools/adb"; DEVICE=emulator-5580; NAME=PiLauncher_Fold
adb() { "$ADB" -s "$DEVICE" "$@"; }
mine() { [ "$(adb emu avd name 2>/dev/null | head -1 | tr -d '\r')" = "$NAME" ] || { echo "$DEVICE is not $NAME" >&2; exit 1; }; }
wake() { adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; }

case "${1:-}" in
  start)
    if adb get-state >/dev/null 2>&1; then mine; else
      nohup "$SDK/emulator/emulator" -avd "$NAME" -no-window -no-audio -no-boot-anim -port 5580 -gpu auto >"${TMPDIR:-/tmp}/pi-launcher-emulator.log" 2>&1 &
      for _ in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 1; done
      mine
    fi
    wake ;;
  # Android's plain image reports the fold but keeps one screen size, so the cover's size is set too.
  open)  mine; adb emu unfold >/dev/null; adb shell cmd device_state state reset >/dev/null; adb shell wm size reset; wake ;;
  cover) mine; adb emu unfold >/dev/null; adb shell wm size 1248x1972; wake ;;
  # This image is off by one: apps hear "half open" in the state it calls closed.
  half)  mine; adb shell wm size reset; adb shell cmd device_state state 1 >/dev/null; wake ;;
  home)  mine; adb shell input keyevent KEYCODE_HOME ;;
  shot)  mine; adb exec-out screencap -p > "$2" ;;
  install) mine; adb install -r "$2" | tail -1 ;;
  stop)  mine; adb emu kill ;;
  *) sed -n 2,4p "$0"; exit 1 ;;
esac
