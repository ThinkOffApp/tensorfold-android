#!/bin/sh
# A Play release must say whether the bridges stay open (test tracks) or lock after the free day (production). Builds
# nothing: gradle only makes its list of tasks. The Slack id is made up, and the signing key is not needed.
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp)
trap 'rm -f "$out"' EXIT HUP INT TERM
list() { SLACK_CLIENT_ID=1.1 ./gradlew --offline -q --dry-run "$@" >"$out" 2>&1; }
refused() {
  if list "$@"; then echo "FAIL: accepted: $*" >&2; exit 1; fi
  grep -q TF_BRIDGES_FREE "$out" || { cat "$out" >&2; exit 1; }
}
accepted() { list "$@" || { echo "FAIL: refused: $*" >&2; cat "$out" >&2; exit 1; }; }
refused bundlePlayRelease
refused :app:assemblePlayRelease
refused bundleRelease                              # all editions, Play's too
refused bPlayRel                                   # gradle's short form
refused bundlePlayRelease -PTF_BRIDGES_FREE=true   # would have meant "locks"
accepted bundlePlayRelease -PTF_BRIDGES_FREE=1
accepted bundlePlayRelease -PTF_BRIDGES_FREE=0
accepted bundlePlayDebug
accepted assembleGithubRelease
accepted assembleControlDebug
echo "test-play-release ok"
