#!/bin/sh
# The community's one build setting, TF_COMMUNITY_URL: empty unless it is given, a release takes only https, a debug build
# only a server on this computer, except the APK on GitHub (-PTF_GITHUB_RELEASE=1). Compiles two small classes and otherwise only asks Gradle for its plan.
set -eu
cd "$(dirname "$0")/.."
log=$(mktemp)
trap 'rm -f "$log"' EXIT HUP INT TERM
run() { ./gradlew --offline --max-workers=4 -q "$@" > "$log" 2>&1; }
ok() { if run "$@"; then echo "ok: $*"; else echo "FAILED, should work: $*"; tail -20 "$log"; exit 1; fi; }
no() { if run "$@"; then echo "FAILED, should be refused: $*"; exit 1; elif grep -q TF_COMMUNITY_URL "$log"; then echo "refused: $*"; else echo "FAILED for another reason: $*"; tail -20 "$log"; exit 1; fi; }
is() {
  got=$(grep -rh COMMUNITY_URL "app/build/generated/source/buildConfig/github/$1/com/thinkoff/tensorfold/BuildConfig.java" | sed 's/.*= "\(.*\)";/\1/')
  if [ "$got" = "$2" ]; then echo "ok: $1 has \"$got\""; else echo "FAILED: $1 has \"$got\", not \"$2\""; exit 1; fi
}
ok :app:generateGithubReleaseBuildConfig :app:generateGithubDebugBuildConfig
is release ""; is debug ""
ok -PTF_COMMUNITY_URL=https://rooms.localfrontier.app :app:generateGithubReleaseBuildConfig :app:generateGithubDebugBuildConfig
is release https://rooms.localfrontier.app; is debug https://rooms.localfrontier.app
ok -PTF_COMMUNITY_URL=http://10.0.2.2:8787 :app:generateGithubReleaseBuildConfig :app:generateGithubDebugBuildConfig
is release ""; is debug http://10.0.2.2:8787
ok --dry-run -PTF_COMMUNITY_URL=https://rooms.localfrontier.app :app:assembleGithubRelease
ok --dry-run -PTF_COMMUNITY_URL=http://10.0.2.2:8787 :app:assembleGithubDebug
ok --dry-run -PTF_BRIDGES_FREE=0 -PTF_SLACK=0 :app:bundlePlayRelease
no --dry-run -PTF_COMMUNITY_URL=http://10.0.2.2:8787 :app:assembleGithubRelease
no --dry-run -PTF_COMMUNITY_URL=http://10.0.2.2:8787 -PTF_BRIDGES_FREE=0 -PTF_SLACK=0 :app:bundlePlayRelease
no --dry-run -PTF_COMMUNITY_URL=https://rooms.localfrontier.app :app:assembleGithubDebug
ok --dry-run -PTF_GITHUB_RELEASE=1 -PTF_COMMUNITY_URL=https://rooms.localfrontier.app :app:assembleGithubDebug
no --dry-run -PTF_COMMUNITY_URL=https://rooms.localfrontier.app/ :app:assembleGithubRelease
no --dry-run -PTF_COMMUNITY_URL=http://rooms.localfrontier.app :app:assembleGithubRelease
no --dry-run -PTF_COMMUNITY_URL=https://user@rooms.localfrontier.app :app:assembleGithubRelease
echo "Community setting: all checks passed"
