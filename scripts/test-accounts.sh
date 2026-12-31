#!/bin/sh
# -PTF_GOOGLE_ACCOUNTS, -PTF_SLACK and -PTF_OUTLOOK, on and off: first what gradle writes for the app (nothing is built),
# then the app's texts and refusals with those values.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
jar=$(ls "${GRADLE_USER_HOME:-$HOME/.gradle}"/caches/modules-2/files-2.1/org.json/json/20240303/*/json-20240303.jar | head -1)
android=${ANDROID_JAR:-$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/platforms/android-*/android.jar | sort -V | tail -1)}
src=com/thinkoff/tensorfold/BuildConfig.java

try() {   # edition, build type, the values expected for Google, Slack and Outlook, then gradle's flags
  edition=$1 type=$2 google=$3 slack=$4 outlook=$5
  shift 5
  name="$(echo "$edition" | cut -c1 | tr a-z A-Z)$(echo "$edition" | cut -c2-)$(echo "$type" | cut -c1 | tr a-z A-Z)$(echo "$type" | cut -c2-)"
  ./gradlew --offline -q ":app:generate${name}BuildConfig" "$@"
  made=app/build/generated/source/buildConfig/$edition/$type/$src
  for want in "GOOGLE_ACCOUNTS = $google" "SLACK = $slack" "OUTLOOK = $outlook"; do
    grep -q " $want;" "$made" || { echo "FAIL: $edition $type $*: not $want" >&2; exit 1; }
  done
  out=$(mktemp -d "$tmp/XXXXXX")
  "${JAVA_HOME:+$JAVA_HOME/bin/}javac" -nowarn -encoding UTF-8 -cp "$jar:$android" -d "$out" \
    -sourcepath app/src/main/java:app/src/nogroup/java:app/src/github/java:app/src/nocontrol/java "$made" tests/AccountsTest.java
  "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$out:$jar:$android" com.thinkoff.tensorfold.AccountsTest "$edition" "$google" "$slack" "$outlook"
}
try github debug true true true
try control debug true true true
try play debug true true true
try play release true true true -PSLACK_CLIENT_ID=1.1 -PTF_BRIDGES_FREE=0
try play release false false false -PTF_BRIDGES_FREE=0 -PTF_GOOGLE_ACCOUNTS=0 -PTF_SLACK=0 -PTF_OUTLOOK=0
try play release true false false -PTF_BRIDGES_FREE=0 -PTF_SLACK=0 -PTF_OUTLOOK=0
try play release false true false -PSLACK_CLIENT_ID=1.1 -PTF_BRIDGES_FREE=0 -PTF_GOOGLE_ACCOUNTS=0 -PTF_OUTLOOK=0
try play release false false true -PTF_BRIDGES_FREE=0 -PTF_GOOGLE_ACCOUNTS=0 -PTF_SLACK=0
try github debug true true false -PTF_OUTLOOK=0
for bad in -PTF_GOOGLE_ACCOUNTS=false -PTF_SLACK=no -PTF_OUTLOOK=2; do
  if ./gradlew --offline -q --dry-run assembleGithubDebug "$bad" >/dev/null 2>&1; then echo "FAIL: accepted $bad" >&2; exit 1; fi
done
if ./gradlew --offline -q --dry-run bundlePlayRelease -PTF_BRIDGES_FREE=0 >/dev/null 2>&1; then echo "FAIL: Slack without its client id" >&2; exit 1; fi
echo "test-accounts ok"
