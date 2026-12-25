#!/bin/sh
# Run Gradle for this project on angel: AGP requires Linux userland (Ubuntu compat).
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
. "$ROOT/scripts/setup-android-env.sh"
LINUX_JDK="$HOME/opt/jdk-21.0.5+11"
if [ -f "$LINUX_JDK/bin/java" ]; then
  JAVA_HOME="$LINUX_JDK"
fi
exec /compat/ubuntu/bin/bash -c "
export JAVA_HOME='$JAVA_HOME'
export ANDROID_HOME='$ANDROID_HOME'
export ANDROID_SDK_ROOT='$ANDROID_SDK_ROOT'
export ANDROID_NDK_HOME='$ANDROID_NDK_HOME'
export ZIG='$ZIG'
export NDK_HOST_TAG='$NDK_HOST_TAG'
export PATH='/usr/bin:/bin:$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH'
unset LD_LIBRARY_PATH
cd '$ROOT' && ./gradlew \"\$@\"
" _ "$@"