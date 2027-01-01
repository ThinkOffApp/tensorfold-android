#!/bin/sh
# Source before building tensorfold-android on angel (FreeBSD + Linux NDK host tools).
# Android Gradle Plugin needs a Linux JDK and OS; use Temurin on FreeBSD hosts.
if [ -x "$HOME/opt/jdk-21.0.5+11/bin/java" ]; then
  export JAVA_HOME="${JAVA_HOME:-$HOME/opt/jdk-21.0.5+11}"
else
  export JAVA_HOME="${JAVA_HOME:-/usr/local/openjdk17}"
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.2.12479018}"
export ZIG="${ZIG:-$HOME/opt/zig-0.17.1/zig}"
export NDK_HOST_TAG="${NDK_HOST_TAG:-linux-x86_64}"
NDK_TOOL="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$NDK_HOST_TAG"
# NDK host LD_LIBRARY_PATH belongs in build-native.sh only (breaks Linux JDK / Gradle).
# angel/FreeBSD: /usr/bin/awk alternatives symlink often does not execute; engine build needs awk.
mkdir -p "$HOME/.local/ndk-build-bin"
if [ -x /compat/ubuntu/usr/bin/mawk ] || [ -x /compat/linux/usr/bin/mawk ] ||
   ! command -v awk >/dev/null 2>&1 || ! awk 'BEGIN{exit 0}' 2>/dev/null; then
  cat > "$HOME/.local/ndk-build-bin/awk" <<'EOF'
#!/bin/sh
if [ -x /compat/ubuntu/usr/bin/mawk ]; then
  exec /compat/ubuntu/usr/bin/mawk "$@"
elif [ -x /compat/linux/usr/bin/mawk ]; then
  exec /compat/linux/usr/bin/mawk "$@"
else
  exec /usr/bin/mawk "$@"
fi
EOF
  chmod +x "$HOME/.local/ndk-build-bin/awk"
fi
export PATH="$HOME/.local/ndk-build-bin:/usr/bin:/bin:/usr/local/bin:/usr/local/sbin:/sbin:$NDK_TOOL/bin:$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
