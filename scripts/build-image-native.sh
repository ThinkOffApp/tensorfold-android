#!/bin/sh
# Builds the image generation native libraries into app/src/main/jniLibs/arm64-v8a:
#   libstable-diffusion.so  stable-diffusion.cpp (MIT, Vulkan backend)
#   liblfimage.so           JNI bridge (app/src/main/cpp/image_jni.cpp)
#   libc++_shared.so        NDK C++ runtime
# Also builds standalone Android arm64 benchmark CLI .native/image/lfimage-cli.
set -eu
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Android NDK directory (27.2 is the tested one)}"
: "${SDCPP_SRC_DIR:?Set SDCPP_SRC_DIR to a stable-diffusion.cpp checkout}"
: "${SDCPP_BUILD_DIR:?Set SDCPP_BUILD_DIR to the Android arm64-v8a CMake build directory for stable-diffusion.cpp}"

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
HOST=${NDK_HOST_TAG:-darwin-x86_64}
TOOL="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
OUT="$ROOT/.native/image"
mkdir -p "$OUT" "$JNI"

SD_LIB=$(find "$SDCPP_BUILD_DIR" -maxdepth 3 -name "libstable-diffusion.so" | head -n 1)
if [ -z "$SD_LIB" ]; then
  echo "libstable-diffusion.so not found under $SDCPP_BUILD_DIR" >&2
  exit 1
fi
SD_DIR=$(dirname "$SD_LIB")

"$TOOL/bin/aarch64-linux-android28-clang++" -O2 -std=c++17 -fPIC -shared \
  -I"$SDCPP_SRC_DIR/include" \
  -I"$SDCPP_SRC_DIR/thirdparty" \
  "$ROOT/app/src/main/cpp/image_jni.cpp" \
  -L"$SD_DIR" -lstable-diffusion -llog -lm \
  -Wl,-z,max-page-size=16384 -Wl,-soname,liblfimage.so \
  -o "$OUT/liblfimage.so"

if [ -f "$ROOT/app/src/main/cpp/lfimage_cli.cpp" ]; then
  "$TOOL/bin/aarch64-linux-android28-clang++" -O2 -std=c++17 \
    -I"$SDCPP_SRC_DIR/include" \
    -I"$SDCPP_SRC_DIR/thirdparty" \
    "$ROOT/app/src/main/cpp/lfimage_cli.cpp" \
    -L"$SD_DIR" -lstable-diffusion -lm \
    -Wl,-rpath,'$ORIGIN' -Wl,-z,max-page-size=16384 \
    -o "$OUT/lfimage-cli"
fi

"$TOOL/bin/llvm-strip" --strip-debug -o "$JNI/libstable-diffusion.so" "$SD_LIB"
"$TOOL/bin/llvm-strip" --strip-debug -o "$JNI/liblfimage.so" "$OUT/liblfimage.so"
cp "$TOOL/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$JNI/libc++_shared.so"

echo "image native libraries in $JNI:"
ls -lh "$JNI/libstable-diffusion.so" "$JNI/liblfimage.so" "$JNI/libc++_shared.so"
