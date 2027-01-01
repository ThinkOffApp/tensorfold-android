#!/bin/sh
# Rebuild tensorfold-android main and install on every adb-connected phone when origin/main changes.
set -u
W=/home/green/workspace/tf-main-deploy; SRC=/home/green/workspace/tensorfold-android
STATE=/home/green/workspace/.tf-phone-autodeploy.last; LOG=/home/green/workspace/tf-phone-autodeploy.log
LOCK=/tmp/tf-phone-autodeploy.lock
mkdir "$LOCK" 2>/dev/null || exit 0; trap 'rmdir "$LOCK"' EXIT
exec >>"$LOG" 2>&1
cd "$W" || exit 1
git fetch -q origin main || exit 1
NEW=$(git rev-parse origin/main); OLD=$(cat "$STATE" 2>/dev/null)
DEVS=$(adb devices | awk 'NR>1 && $2=="device"{print $1}')
[ -z "$DEVS" ] && exit 0
if [ "$NEW" != "$OLD" ]; then
  echo "$(date) building $NEW"
  git checkout -q --detach "$NEW" || exit 1
  cp "$SRC"/app/src/main/jniLibs/arm64-v8a/*.so app/src/main/jniLibs/arm64-v8a/
  # The JNI bridge must match this commit's Java (e.g. DocumentEngine); never reuse a stale copy.
  T=/home/green/Android/Sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64; J=app/src/main/jniLibs/arm64-v8a; mkdir -p .native
  "$T/bin/clang" --target=aarch64-linux-android28 --sysroot="$T/sysroot" -nostdlib -O2 -fPIC -shared app/src/main/cpp/chat_jni.c -L "$J" -L "$T/sysroot/usr/lib/aarch64-linux-android/28" -ltensorfold_vulkan -llog -lc -Wl,-z,defs -Wl,-z,max-page-size=16384 -Wl,-soname,libtensorfold_chat.so -o .native/libtensorfold_chat.so || { echo "$(date) JNI build FAILED"; exit 1; }
  "$T/bin/llvm-strip" --strip-debug -o "$J/libtensorfold_chat.so" .native/libtensorfold_chat.so
  sh scripts/assemble-github-debug.sh --skip-native || { echo "$(date) build FAILED"; exit 1; }
  echo "$NEW" > "$STATE"; : > "$STATE.installed"
fi
A=$W/app/build/outputs/apk/github/debug/app-github-debug.apk
for s in $DEVS; do
  grep -qx "$s" "$STATE.installed" 2>/dev/null && continue
  if adb -s "$s" install -r "$A" | grep -q Success; then echo "$s" >> "$STATE.installed"; echo "$(date) installed $NEW on $s"; else echo "$(date) install FAILED on $s"; fi
done
