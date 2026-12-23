#!/bin/bash
# Runs the app's tests that need a real Android: scripts/device-tests.sh [emulator|tiles|a35] [one test class]
# It makes the dev build the home app while they run, then puts the old one back.
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/device.sh; pick_device "${1:-emulator}"
only=${2:+-e class com.ryderdavid.pilauncher.$2}
out=.tmp/device; mkdir -p "$out"
./gradlew -q :app:assembleDebug :app:assembleDebugAndroidTest :fixture:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk | tail -1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | tail -1
adb push -q fixture/build/outputs/apk/debug/fixture-debug.apk /data/local/tmp/pi-fixture.apk
before=$(adb shell cmd role get-role-holders android.app.role.HOME | tr -d '\r')
restore() { [ -n "$before" ] && adb shell cmd role add-role-holder android.app.role.HOME "$before" >/dev/null || true; adb shell rm -f /data/local/tmp/pi-fixture.apk; }
trap restore EXIT
adb shell cmd role add-role-holder android.app.role.HOME com.ryderdavid.pilauncher.dev
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
adb shell am instrument -w -r $only com.ryderdavid.pilauncher.dev.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' > "$out/${1:-emulator}.txt"
python3 -I - "$out/${1:-emulator}.txt" "$out/${1:-emulator}.xml" <<'PY'
import sys, re
from xml.sax.saxutils import quoteattr
fields, cases, stack = {}, [], ""
for line in open(sys.argv[1]):
    line = line.rstrip("\n")
    if m := re.match(r"INSTRUMENTATION_STATUS: (\w+)=(.*)", line): fields[m[1]] = m[2]; last = m[1]
    elif m := re.match(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", line):
        if m[1] != "1" and "test" in fields: cases.append((fields.get("class", ""), fields["test"], int(m[1]), fields.get("stack", "")))
        fields = {}
    elif fields and "last" in globals(): fields[last] = fields.get(last, "") + "\n" + line
bad = [c for c in cases if c[2] in (-1, -2)]
with open(sys.argv[2], "w") as f:
    f.write(f'<testsuite name="device" tests="{len(cases)}" failures="{len(bad)}">\n')
    for name, test, code, stack in cases:
        f.write(f"<testcase classname={quoteattr(name)} name={quoteattr(test)}>")
        f.write(f"<failure message={quoteattr(stack[:2000])}/>" if code in (-1, -2) else "<skipped/>" if code in (-3, -4) else "")
        f.write("</testcase>\n")
    f.write("</testsuite>\n")
for name, test, code, stack in cases: print("ok  " if code == 0 else "skip" if code in (-3, -4) else "FAIL", test, "" if code == 0 else stack.split("\n")[0][:300])
if not cases: print(open(sys.argv[1]).read()[-1500:])
sys.exit(1 if bad or not cases else 0)
PY
