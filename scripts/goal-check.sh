#!/bin/bash
# Proves the nine points at the end of docs/BUILD.md, one line each, on a clean and pushed main.
#   scripts/goal-check.sh            runs everything that this Mac can do by itself, and reads the results of the
#                                    last runs on the two phones. They count only for the exact APK in dist/.
#   scripts/goal-check.sh --phones   runs the phones too (about an hour)
cd "$(dirname "$0")/.." || exit 1
version=1.0.2; service_version=1.0.1; apk=dist/pi-launcher-$version.apk; out=$PWD/.tmp/goal; rm -rf "$out"; mkdir -p "$out"
OPENSPEC="$HOME/.pi/agent/npm/node_modules/@fission-ai/openspec/bin/openspec.js"
bad=0
say() { if [ "$1" = 0 ]; then echo "PASS  $2"; else echo "FAIL  $2"; bad=1; fi; }
sha() { shasum -a 256 "$1" 2>/dev/null | cut -c1-64; }

git fetch -q origin main --tags
[ "$(git branch --show-current)" = main ] && [ -z "$(git status --porcelain)" ] && [ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ]
say $? "0. on main, clean and pushed: $(git log -1 --format='%h %s' | cut -c1-70)"

if [ "${1:-}" = --phones ]; then
  for phone in emulator a35; do scripts/device-tests.sh $phone </dev/null >"$out/device-$phone.log" 2>&1; python3 scripts/journeys.py $phone --release >"$out/journeys-$phone.log" 2>&1; done
fi

# 1. The suites, in full, both at the same time. The app's slow part is in, so nothing is left out.
rm -rf app/build/test-results
(cd service && npx tsc --noEmit -p . && node --disable-warning=ExperimentalWarning --test --test-timeout=180000 --test-concurrency=4 --test-reporter=junit --test-reporter-destination="$out/service.xml" --test-reporter=spec --test-reporter-destination=stdout "test/**/*.test.ts") >"$out/service.log" 2>&1 & service=$!
# --rerun: a stored result of an earlier run is not a run.
./gradlew -q :app:testDebugUnitTest --rerun :app:lintDebug -Pslow=true </dev/null >"$out/app.log" 2>&1; app=$?
wait $service; service=$?
cp app/build/test-results/testDebugUnitTest/*.xml "$out"/ 2>/dev/null; cp .tmp/device/*.xml "$out"/ 2>/dev/null
count() { python3 - "$@" <<'PY'
import re, sys
# A test that is skipped needs a bead. These are the only two reasons.
KNOWN = {"The phone understands speech by itself": "pil-9r6", "Two answers after each other": "pil-9r6", "Unlock the front door": "pil-284.8", "Answer from a notification": "pil-3l6"}
tests = failed = 0; skipped = []
for name in sys.argv[1:]:
    text = open(name).read()
    for case in re.finditer(r"<testcase\b([^>]*?)(?:/>|>(.*?)</testcase>)", text, re.S):
        tests += 1; body = case[2] or ""; title = re.search(r'\bname="([^"]*)"', case[1])[1]
        if "<failure" in body or "<error" in body: failed += 1
        elif "<skipped" in body: skipped.append(title)
why = {k: b for s in skipped for k, b in KNOWN.items() if k in s}
unknown = [s for s in skipped if not any(k in s for k in KNOWN)]
print(f"{tests} tests, {failed} failed, {len(skipped)} skipped" + (f" ({', '.join(f'{k}: bead {b}' for k, b in why.items())})" if why else "") + (f", WITHOUT A BEAD: {unknown[:5]}" if unknown else ""))
sys.exit(1 if failed or unknown or not tests else 0)
PY
}
s=$(count "$out/service.xml"); a=$?; [ $service = 0 ] && [ $a = 0 ]; say $? "1. service: $s"
s=$(count app/build/test-results/testDebugUnitTest/*.xml); a=$?; [ $app = 0 ] && [ $a = 0 ]; say $? "1. app: $s"
s=$(count .tmp/device/*.xml); say $? "1. on real Android: $s"

# 2. Scenarios.
s=$(node scripts/scenarios.mjs "$out"/*.xml); say $? "2. $(echo "$s" | head -1)"; echo "$s" | grep missing

# 3. Kills.
(cd service && KILLS=50 node --disable-warning=ExperimentalWarning --test --test-reporter=spec test/kill.slow.ts) </dev/null >"$out/kills.log" 2>&1
say $? "3. $(grep -m1 -iE '[0-9]+ kills' "$out/kills.log" | sed 's/^[^0-9]*//' | cut -c1-160)"

# 4. OpenSpec.
s=$(node "$OPENSPEC" validate --all --strict 2>&1 | grep Totals); open=$(grep -rhE '^\s*- \[ \]' --include=tasks.md openspec/changes | wc -l | tr -d ' ')
[[ "$s" == *" 0 failed"* ]] && [ "$open" = 0 ]; say $? "4. OpenSpec strict: $s; $(grep -rhE '^\s*- \[x\]' --include=tasks.md openspec/changes | wc -l | tr -d ' ') tasks ticked, $open not"

# 5. Beads.
s=$(bd list --status=open,in_progress,blocked --json --limit 0 | python3 -c 'import json,sys; b=json.load(sys.stdin); left=[x["id"] for x in b if "owner" not in (x.get("labels") or [])]; print(f"{len(b)} open beads, all for the owner" if not left else f"open: {left}"); sys.exit(bool(left))'); say $? "5. $s"

# 6. The service, for real: its installed copy, its private address, and a kill.
address=$(python3 -c 'import json,os; print(json.load(open(os.path.expanduser("~/.config/pi-launcher/config.json")))["publicUrl"].rstrip("/"))')
running=$("$HOME/.local/bin/pi-launcher" version); pid=$(launchctl print "gui/$(id -u)/com.ryderdavid.pi-launcher" | awk '/^\tpid =/{print $3}')
from=$(ps -o command= -p "$pid" | grep -o '/[^ ]*main.ts')
curl -sf --max-time 10 "$address/health" >/dev/null; private=$?
kill -9 "$pid"; for i in $(seq 60); do sleep .5; curl -sf --max-time 2 http://127.0.0.1:4310/health >/dev/null && break; done
after=$(launchctl print "gui/$(id -u)/com.ryderdavid.pi-launcher" | awk '/^\tpid =/{print $3}'); curl -sf --max-time 10 "$address/health" >/dev/null; again=$?
[[ "$running" == $service_version-* ]] && [[ "$from" == "$HOME/.local/share/pi-launcher/app/"* ]] && [ $private = 0 ] && [ $again = 0 ] && [ -n "$after" ] && [ "$after" != "$pid" ]
say $? "6. the service runs $running from its installed copy, answers on its private address, and was back after a hard kill"

# 7. and 8. The APK, and what was done with exactly this file on both phones.
cert=$("${ANDROID_HOME:-/Volumes/WorkStore/Development/Android/sdk}/build-tools/37.0.0/apksigner" verify --print-certs "$apk" 2>/dev/null | grep -c 937d186cea27)
git rev-parse -q --verify "refs/tags/v$version" >/dev/null && git ls-remote --exit-code --tags origin "v$version" >/dev/null; tagged=$?
[ -z "$(git diff --name-only "v$version" HEAD -- app ':!app/src/test' ':!app/src/androidTest' gradle gradle.properties build.gradle.kts settings.gradle.kts catalog)" ]; same=$?
[ "$cert" = 1 ] && [ $tagged = 0 ] && [ $same = 0 ]; say $? "7. $apk is signed with this app's own key and tagged v$version; nothing that goes into the app has changed since. $(sha "$apk" | cut -c1-16)…"
# Earlier versions stay as they were: their tag, their file, and what was done with it. They are the way back.
for old in 1.0.0 1.0.1; do
  first=dist/pi-launcher-$old.apk; ok=0
  git ls-remote --exit-code --tags origin v$old >/dev/null || ok=1
  for phone in emulator a35; do grep -q "apk=\"$(sha "$first")\"" ".tmp/device-$old/journeys-$phone.xml" && ! grep -q "<failure" ".tmp/device-$old/journeys-$phone.xml" || ok=1; done
  say $ok "7. $first is still there and tagged v$old; its own installs and journeys passed on both phones. $(sha "$first" | cut -c1-16)…"
done
for phone in emulator a35; do
  python3 - ".tmp/device/journeys-$phone.xml" "$(sha "$apk")" "$phone" <<'PY'
import re, sys
file, sha, phone = sys.argv[1:]
try: text = open(file).read()
except OSError: print(f"FAIL  7. and 8. nothing was run on {phone}"); sys.exit(1)
same = f'apk="{sha}"' in text; when = re.search(r'timestamp="([^"]*)"', text)
cases = [(m[1], "<failure" in (m[2] or ""), "<skipped" in (m[2] or "")) for m in re.finditer(r'<testcase [^>]*?\bname="([^"]*)"[^>]*?(?:/>|>(.*?)</testcase>)', text, re.S)]
rows = len(re.findall(r"^\| [^|]+ \| \d+ \|", open("docs/JOURNEYS.md").read(), re.M)); ways = 2 if phone == "emulator" else 1
release = [c for c in cases if not c[0].startswith("Journeys")]; walks = [c for c in cases if c[0].startswith("Journeys")]
need = {"Fresh install", "Update", "Way back"}
ok7 = same and need <= {c[0] for c in release} and not any(c[1] or c[2] for c in release)
ok8 = same and len(walks) == rows * ways and not any(c[1] for c in walks)
stamp = f"this APK, {when[1] if when else '?'}" if same else "ANOTHER APK"
print(f"{'PASS' if ok7 else 'FAIL'}  7. {phone}: fresh install, update and way back ({stamp})")
print(f"{'PASS' if ok8 else 'FAIL'}  8. {phone}: {len(walks)} of {rows * ways} journeys run, {sum(c[1] for c in walks)} failed, {sum(c[2] for c in walks)} skipped ({stamp})")
sys.exit(0 if ok7 and ok8 else 1)
PY
  [ $? = 0 ] || bad=1
done

# 9. Secrets.
s=$(gitleaks git --no-banner --redact . 2>&1 | sed 's/\x1b\[[0-9;]*m//g' | grep -E 'commits scanned|leaks found' | sed -E 's/^.*INF //' | tr '\n' ' '); gitleaks git --no-banner --redact . >/dev/null 2>&1; say $? "9. gitleaks, the full history: $s"
echo; [ $bad = 0 ] && echo "ALL NINE PASS" || echo "NOT YET"
exit $bad
