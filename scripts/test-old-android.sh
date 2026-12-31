#!/bin/sh
# No call that is missing on the oldest Android the app installs on (minSdk): such a call compiles, and crashes there.
set -eu
cd "$(dirname "$0")/.."
bad=0
for v in githubDebug playDebug; do
  report=app/build/reports/lint-results-$v.txt
  [ ! -f "$report" ] || unlink "$report"
  ./gradlew --offline -q ":app:lintReport$(echo "$v" | cut -c1 | tr a-z A-Z)$(echo "$v" | cut -c2-)" >/dev/null 2>&1 || true
  [ -s "$report" ] || { echo "FAIL: $v: no lint report" >&2; exit 1; }
  if grep '\[NewApi\]$' "$report"; then bad=1; else echo "$v: ok"; fi
done
exit $bad
