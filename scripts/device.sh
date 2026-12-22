# Sourced by the scripts that touch a phone. Only two are allowed: this project's emulator and the
# A35 test phone. Everything else that is plugged in belongs to someone's daily life.
SDK="${ANDROID_HOME:-/Volumes/WorkStore/Development/Android/sdk}"
ADB="$SDK/platform-tools/adb"
pick_device() {
  case "${1:-emulator}" in
    emulator) DEVICE=emulator-5580
      [ "$("$ADB" -s $DEVICE emu avd name 2>/dev/null | head -1 | tr -d '\r')" = PiLauncher_Fold ] || { echo "start it first: scripts/emulator.sh start" >&2; exit 1; } ;;
    a35) DEVICE=RFCX40K712T
      [ "$("$ADB" -s $DEVICE shell getprop ro.product.model 2>/dev/null | tr -d '\r')" = SM-A356U ] || { echo "the A35 test phone isn't connected" >&2; exit 1; } ;;
    *) echo "only 'emulator' or 'a35'" >&2; exit 1 ;;
  esac
}
adb() { "$ADB" -s "$DEVICE" "$@"; }
