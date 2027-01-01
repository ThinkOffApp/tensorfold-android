#!/bin/sh
# Builds the audio generation native library into app/src/main/jniLibs/arm64-v8a:
#   liblfaudio.so   JNI bridge + statically linked sa3.cpp & private ggml (all ggml symbols hidden)
#   libc++_shared.so  NDK C++ runtime
set -eu
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Android NDK directory (27.2 is the tested one)}"
: "${SA3_SRC_DIR:?Set SA3_SRC_DIR to a betweentwomidnights/sa3.cpp checkout}"
: "${SA3_BUILD_DIR:?Set SA3_BUILD_DIR to the Android arm64-v8a static CMake build directory for sa3.cpp}"

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
HOST=${NDK_HOST_TAG:-darwin-x86_64}
TOOL="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
OUT="$ROOT/.native/audio"
mkdir -p "$OUT" "$JNI"

SA3_A=$(find "$SA3_BUILD_DIR" -maxdepth 3 -name "libsa3.a" | head -n 1)
GGML_A=$(find "$SA3_BUILD_DIR" -maxdepth 4 -name "libggml.a" | head -n 1)
GGML_BASE_A=$(find "$SA3_BUILD_DIR" -maxdepth 4 -name "libggml-base.a" | head -n 1)
GGML_CPU_A=$(find "$SA3_BUILD_DIR" -maxdepth 4 -name "libggml-cpu.a" | head -n 1)
GGML_VK_A=$(find "$SA3_BUILD_DIR" -maxdepth 4 -name "libggml-vulkan.a" | head -n 1 || true)

for req in "$SA3_A" "$GGML_A" "$GGML_BASE_A" "$GGML_CPU_A"; do
  if [ -z "$req" ] || [ ! -f "$req" ]; then
    echo "Missing required static archive under $SA3_BUILD_DIR" >&2
    exit 1
  fi
done

VK_FLAGS=""
if [ -n "$GGML_VK_A" ] && [ -f "$GGML_VK_A" ]; then
  VK_FLAGS="$GGML_VK_A -lvulkan"
fi

"$TOOL/bin/aarch64-linux-android29-clang++" -O2 -std=c++17 -fPIC -shared \
  -fvisibility=hidden -fvisibility-inlines-hidden \
  -I"$SA3_SRC_DIR/src" \
  "$ROOT/app/src/main/cpp/audio_jni.cpp" \
  -Wl,--start-group \
  "$SA3_A" "$GGML_A" "$GGML_CPU_A" $VK_FLAGS "$GGML_BASE_A" \
  -Wl,--end-group \
  -llog -lm -ldl \
  -Wl,--exclude-libs,ALL \
  -Wl,--version-script="$ROOT/app/src/main/cpp/lfaudio.map" \
  -Wl,-z,max-page-size=16384 -Wl,-soname,liblfaudio.so \
  -o "$OUT/liblfaudio.so"

"$TOOL/bin/llvm-strip" --strip-debug -o "$JNI/liblfaudio.so" "$OUT/liblfaudio.so"
cp "$TOOL/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$JNI/libc++_shared.so"

if [ -f "$ROOT/app/src/main/cpp/lfaudio_cli.cpp" ]; then
  "$TOOL/bin/aarch64-linux-android29-clang++" -O2 -std=c++17 \
    -I"$SA3_SRC_DIR/src" \
    "$ROOT/app/src/main/cpp/lfaudio_cli.cpp" \
    -Wl,--start-group \
    "$SA3_A" "$GGML_A" "$GGML_CPU_A" $VK_FLAGS "$GGML_BASE_A" \
    -Wl,--end-group \
    -llog -lm -ldl \
    -Wl,-rpath,'$ORIGIN' -Wl,-z,max-page-size=16384 \
    -o "$OUT/lfaudio-cli"
  "$TOOL/bin/llvm-strip" --strip-debug "$OUT/lfaudio-cli"
fi

# Verify zero ggml/sa3 symbols leak into dynamic symbol table (prevents clash with liblfimage.so).
LEAKED=$("$TOOL/bin/llvm-nm" -D --defined-only "$JNI/liblfaudio.so" | grep -E ' (ggml_|sa3_)' || true)
if [ -n "$LEAKED" ]; then
  echo "ERROR: leaked ggml/sa3 dynamic symbols in liblfaudio.so:" >&2
  echo "$LEAKED" >&2
  exit 1
fi

echo "audio native libraries in $JNI (0 leaked ggml/sa3 symbols):"
ls -lh "$JNI/liblfaudio.so" "$JNI/libc++_shared.so"
