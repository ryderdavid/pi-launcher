#!/bin/bash
# The everyday check. Independent parts run side by side. Slow tests are in check-slow.sh.
cd "$(dirname "$0")/.." || exit 1
# The service locks Pi in with a limit that older versions of Node don't know. Every run would fail there, without saying why.
node --permission --allow-net -e 0 2>/dev/null || { echo "This Node ($(node --version), $(command -v node)) is too old for the service. Put a newer one first in PATH." >&2; exit 1; }
out=$PWD/.tmp/check; rm -rf "$out"; mkdir -p "$out"
part() { local name=$1; shift; ( if "$@" >"$out/$name.log" 2>&1; then echo "ok    $name"; else echo "FAIL  $name (see $out/$name.log)"; touch "$out/$name.failed"; fi ) & }
service_tests() { (cd service && node --disable-warning=ExperimentalWarning --test --test-timeout=180000 --test-concurrency=4 --test-reporter=junit --test-reporter-destination=$out/service.xml --test-reporter=spec --test-reporter-destination=stdout "test/**/*.test.ts"); }
types() { (cd service && npx tsc --noEmit -p .); }
# "clean" for test results only, so an old result can never count.
app_tests() { rm -rf app/build/test-results owl/build/test-results; ./gradlew -q :owl:test :app:testDebugUnitTest :app:lintDebug; }
part types types
part app app_tests
part service service_tests
part openspec node "$HOME/.pi/agent/npm/node_modules/@fission-ai/openspec/bin/openspec.js" validate --all --strict
part secrets gitleaks git --no-banner --redact .
wait
grep -hE '^ℹ (tests|pass|fail|skipped) ' "$out/service.log" | tr '\n' ' '; echo
cp app/build/test-results/testDebugUnitTest/*.xml owl/build/test-results/test/*.xml "$out"/ 2>/dev/null
# Results from the last run on a real Android, made by device-tests.sh.
cp .tmp/device/*.xml "$out"/ 2>/dev/null
[ -f "$out/service.xml" ] && node scripts/scenarios.mjs ${SCENARIOS_OF:+--only "$SCENARIOS_OF"} "$out"/*.xml | head -${MISSING:-12}
! ls "$out"/*.failed >/dev/null 2>&1
