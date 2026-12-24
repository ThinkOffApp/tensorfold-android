#!/bin/sh
# Builds app/src/control/jniLibs/arm64-v8a/libui_tars_jni.so (Control edition only):
#   Statically links app/src/control/cpp/ui_tars_jni.cpp against llama.cpp (libmtmd, libllama, libggml*)
#   for arm64-v8a CPU-only visual grounding (UI-TARS-2B-SFT).
#
# Tested toolchain:
#   - llama.cpp commit: 59b716523f1ba73be12a9f0f51eb4c072b7fa523 (tag b12973)
#   - Android NDK:      27.2.12479018 (ANDROID_PLATFORM=android-28, ANDROID_ABI=arm64-v8a)
#
# Usage:
#   LLAMA_CPP_DIR=/path/to/llama.cpp ANDROID_NDK_HOME=$HOME/Library/Android/sdk/ndk/27.2.12479018 \
#     sh scripts/build-ui-tars-jni.sh
set -eu

PIN_COMMIT="59b716523f1ba73be12a9f0f51eb4c072b7fa523"
TESTED_NDK="27.2.12479018"

: "${LLAMA_CPP_DIR:?Set LLAMA_CPP_DIR to a llama.cpp checkout at commit $PIN_COMMIT (tag b12973)}"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to Android NDK $TESTED_NDK}"

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
HEAD=$(git -C "$LLAMA_CPP_DIR" rev-parse HEAD)
if [ "$HEAD" != "$PIN_COMMIT" ] && [ "${TF_ALLOW_UNPINNED:-0}" != 1 ]; then
  echo "llama.cpp checkout is at $HEAD, pinned commit is $PIN_COMMIT (set TF_ALLOW_UNPINNED=1 to build anyway)" >&2
  exit 1
fi

HOST=${NDK_HOST_TAG:-darwin-x86_64}
TOOL="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST"
TOOLCHAIN="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
BUILD_DIR=${UI_TARS_BUILD_DIR:-$ROOT/.native/ui-tars-arm64}
JNI_DIR="$ROOT/app/src/control/jniLibs/arm64-v8a"
JOBS=${JOBS:-$(sysctl -n hw.ncpu 2>/dev/null || nproc 2>/dev/null || echo 4)}

mkdir -p "$BUILD_DIR" "$JNI_DIR"

cmake -S "$LLAMA_CPP_DIR" -B "$BUILD_DIR" \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-28 \
  -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_SHARED_LIBS=OFF \
  -DGGML_OPENMP=OFF \
  -DGGML_LLAMAFILE=OFF \
  -DGGML_VULKAN=OFF \
  -DGGML_CPU_KLEIDIAI=OFF \
  -DLLAMA_BUILD_TESTS=OFF \
  -DLLAMA_BUILD_EXAMPLES=OFF \
  -DLLAMA_BUILD_SERVER=OFF \
  -DLLAMA_BUILD_TOOLS=ON \
  -DLLAMA_CURL=OFF \
  -DLLAMA_OPENSSL=OFF

cmake --build "$BUILD_DIR" --target mtmd llama ggml ggml-cpu ggml-base -j "$JOBS"

"$TOOL/bin/aarch64-linux-android28-clang++" \
  -O2 -std=c++17 -fPIC -shared -static-libstdc++ \
  -I"$LLAMA_CPP_DIR/include" \
  -I"$LLAMA_CPP_DIR/ggml/include" \
  -I"$LLAMA_CPP_DIR/tools/mtmd" \
  "$ROOT/app/src/control/cpp/ui_tars_jni.cpp" \
  "$BUILD_DIR/tools/mtmd/libmtmd.a" \
  "$BUILD_DIR/src/libllama.a" \
  "$BUILD_DIR/ggml/src/libggml.a" \
  "$BUILD_DIR/ggml/src/libggml-cpu.a" \
  "$BUILD_DIR/ggml/src/libggml-base.a" \
  -llog -lm -ldl \
  -Wl,-z,max-page-size=16384 \
  -Wl,-soname,libui_tars_jni.so \
  -o "$BUILD_DIR/libui_tars_jni.so"

"$TOOL/bin/llvm-strip" --strip-unneeded \
  -o "$JNI_DIR/libui_tars_jni.so" \
  "$BUILD_DIR/libui_tars_jni.so"

ls -lh "$JNI_DIR/libui_tars_jni.so"
shasum -a 256 "$JNI_DIR/libui_tars_jni.so"
