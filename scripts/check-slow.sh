#!/bin/bash
# The checks that take minutes. Usage: scripts/check-slow.sh [kills]
#   every control on every page is used, then the service is killed 50 times at random moments.
cd "$(dirname "$0")/.." || exit 1
out=$PWD/.tmp/check; mkdir -p "$out"; bad=0
./gradlew -q :app:testDebugUnitTest --tests '*ProductQualityTest*' -Pslow=true </dev/null >"$out/quality.log" 2>&1 && echo "ok    every control on every page" || { echo "FAIL  every control on every page (see $out/quality.log)"; bad=1; }
cp -f app/build/test-results/testDebugUnitTest/*ProductQualityTest.xml "$out"/
(cd service && KILLS="${1:-50}" node --disable-warning=ExperimentalWarning --test --test-reporter=spec test/kill.slow.ts) </dev/null >"$out/kills.log" 2>&1 && echo "ok    $(grep -m1 -iE '[0-9]+ kills' "$out/kills.log" | sed 's/^[^0-9]*//')" || { echo "FAIL  killing the service (see $out/kills.log)"; bad=1; }
exit $bad
