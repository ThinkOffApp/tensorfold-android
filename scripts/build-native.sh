#!/bin/sh
# Builds the app's native libraries into app/src/main/jniLibs/arm64-v8a:
#   libtensorfold_vulkan.so  the TensorFold engine (Vulkan), built by the engine's own vulkan_m1/build_lab.sh
#   libtensorfold_chat.so    the JNI bridge (app/src/main/cpp/chat_jni.c), linked against it
#   libhmx_prefill_skel.so   the NPU's kernels for reading long prompts; prebuilt, copied from HMX_SKEL when that is set
# TENSORFOLD_ENGINE_DIR is a checkout of the engine at the commit in engine-pin.json.
set -eu
: "${TENSORFOLD_ENGINE_DIR:?Set TENSORFOLD_ENGINE_DIR to a TensorFold checkout at the commit in engine-pin.json}"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Android NDK directory (27.2 is the tested one)}"
: "${ZIG:?Set ZIG to the pinned Zig 0.17.1 executable}"
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
PIN=$(sed -n 's/.*"commit": *"\([0-9a-f]*\)".*/\1/p' "$ROOT/engine-pin.json")
HEAD=$(git -C "$TENSORFOLD_ENGINE_DIR" rev-parse HEAD)
if [ "$HEAD" != "$PIN" ] && [ "${TF_ALLOW_UNPINNED:-0}" != 1 ]; then
  echo "engine checkout is at $HEAD, engine-pin.json says $PIN (set TF_ALLOW_UNPINNED=1 to build anyway)" >&2
  exit 1
fi
ENGINE_PATCH="$ROOT/patches/engine/model-file-map.patch"
if [ ! -f "$ENGINE_PATCH" ]; then
  echo "build-native: missing required engine patch $ENGINE_PATCH" >&2
  exit 1
fi
if git -C "$TENSORFOLD_ENGINE_DIR" apply --reverse --check "$ENGINE_PATCH" >/dev/null 2>&1; then
  echo "build-native: model-files.tsv resolver already present"
elif git -C "$TENSORFOLD_ENGINE_DIR" apply --check "$ENGINE_PATCH" >/dev/null 2>&1; then
  git -C "$TENSORFOLD_ENGINE_DIR" apply "$ENGINE_PATCH"
  echo "build-native: applied model-files.tsv resolver"
else
  echo "build-native: engine source does not match the model-files.tsv patch; update patches/engine/model-file-map.patch for this engine pin" >&2
  exit 1
fi
VK_OUT_DIR=${VK_OUT_DIR:-$ROOT/.native}
export VK_OUT_DIR
HOST=${NDK_HOST_TAG:-darwin-x86_64}
TOOL="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST"
ANDROID_CC="${ANDROID_CC:-$TOOL/bin/aarch64-linux-android28-clang}"
ANDROID_STRIP="${ANDROID_STRIP:-$TOOL/bin/llvm-strip}"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$VK_OUT_DIR" "$JNI"

sh "$TENSORFOLD_ENGINE_DIR/vulkan_m1/build_lab.sh"

"$ANDROID_CC" --target=aarch64-linux-android28 --sysroot="$TOOL/sysroot" -nostdlib -O2 -fPIC -shared "$ROOT/app/src/main/cpp/chat_jni.c" \
  -L "$VK_OUT_DIR" -L "$TOOL/sysroot/usr/lib/aarch64-linux-android/28" -ltensorfold_vulkan -llog -lc \
  -Wl,-z,defs -Wl,-z,max-page-size=16384 -Wl,-soname,libtensorfold_chat.so -o "$VK_OUT_DIR/libtensorfold_chat.so"

# Debug info would carry the build machine's paths; the app ships stripped libraries.
"$ANDROID_STRIP" --strip-debug -o "$JNI/libtensorfold_vulkan.so" "$VK_OUT_DIR/libtensorfold_vulkan.so"
"$ANDROID_STRIP" --strip-debug -o "$JNI/libtensorfold_chat.so" "$VK_OUT_DIR/libtensorfold_chat.so"
rm -f "$JNI/libtensorfold_engine.so"
SKEL_SRC="${HMX_SKEL:-${HMX_SKEL_SRC:-$TENSORFOLD_ENGINE_DIR/vulkan_m1/hmx/build/libhmx_prefill_skel.so}}"
if [ -f "$SKEL_SRC" ]; then
  cp "$SKEL_SRC" "$JNI/libhmx_prefill_skel.so"
fi
if [ ! -f "$JNI/libhmx_prefill_skel.so" ] && [ "${TF_NO_NPU:-0}" != 1 ]; then
  echo "libhmx_prefill_skel.so is missing in $JNI: set HMX_SKEL to it, or TF_NO_NPU=1 to build without the NPU" >&2
  exit 1
fi
echo "native libraries in $JNI"
