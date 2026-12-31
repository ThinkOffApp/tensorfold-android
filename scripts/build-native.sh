#!/bin/sh
# Builds the app's native libraries into app/src/main/jniLibs/arm64-v8a:
#   libtensorfold_vulkan.so  the TensorFold engine (Vulkan), built by the engine's own vulkan_m1/build_android_lib.sh
#   libtensorfold_chat.so    the JNI bridge (app/src/main/cpp/chat_jni.c), linked against it
#   libhmx_prefill_skel.so   the NPU's kernels for reading long prompts; prebuilt, copied from HMX_SKEL when that is set
# TENSORFOLD_ENGINE_DIR is a checkout of the engine at the commit in engine-pin.json.
set -eu
: "${TENSORFOLD_ENGINE_DIR:?Set TENSORFOLD_ENGINE_DIR to a TensorFold checkout at the commit in engine-pin.json}"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Android NDK directory (27.2 is the tested one)}"
: "${ZIG:?Set ZIG to a Zig 0.17.0 executable}"
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
PIN=$(sed -n 's/.*"commit": *"\([0-9a-f]*\)".*/\1/p' "$ROOT/engine-pin.json")
HEAD=$(git -C "$TENSORFOLD_ENGINE_DIR" rev-parse HEAD)
if [ "$HEAD" != "$PIN" ] && [ "${TF_ALLOW_UNPINNED:-0}" != 1 ]; then
  echo "engine checkout is at $HEAD, engine-pin.json says $PIN (set TF_ALLOW_UNPINNED=1 to build anyway)" >&2
  exit 1
fi
VK_OUT_DIR=${VK_OUT_DIR:-$ROOT/.native}
export VK_OUT_DIR
HOST=${NDK_HOST_TAG:-darwin-x86_64}
TOOL="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$VK_OUT_DIR" "$JNI"

# Until the engine exports unload itself, extend its entry point in a private build directory.
# Never modify the engine checkout (other builds can use it at the same time).
ENGINE=$(CDPATH= cd -- "$TENSORFOLD_ENGINE_DIR" && pwd)
if ! grep -q 'export fn tf_vk_chat_unload(' "$ENGINE/vulkan_m1/vk_android_chat.zig"; then
  STAGE=$(mktemp -d "$VK_OUT_DIR/chat.XXXXXX")
  trap 'rm -rf "$STAGE"' EXIT
  ln -s "$ENGINE/zig" "$STAGE/zig"
  mkdir -p "$STAGE/vulkan_m1/shaders"
  cp "$ENGINE"/vulkan_m1/shaders/*.comp "$ENGINE"/vulkan_m1/shaders/*.glsl "$STAGE/vulkan_m1/shaders/"
  for source in "$ENGINE"/vulkan_m1/*; do
    if [ -f "$source" ]; then cp "$source" "$STAGE/vulkan_m1/"; fi
  done
  cat "$ROOT/app/src/main/cpp/chat_unload.zig" >> "$STAGE/vulkan_m1/vk_android_chat.zig"
  ENGINE=$STAGE
fi
sh "$ENGINE/vulkan_m1/build_android_lib.sh"

"$TOOL/bin/aarch64-linux-android28-clang" -O2 -fPIC -shared "$ROOT/app/src/main/cpp/chat_jni.c" \
  -L "$VK_OUT_DIR" -ltensorfold_vulkan -Wl,-z,max-page-size=16384 -Wl,-soname,libtensorfold_chat.so -o "$VK_OUT_DIR/libtensorfold_chat.so"

# Debug info would carry the build machine's paths; the app ships stripped libraries.
"$TOOL/bin/llvm-strip" --strip-debug -o "$JNI/libtensorfold_vulkan.so" "$VK_OUT_DIR/libtensorfold_vulkan.so"
"$TOOL/bin/llvm-strip" --strip-debug -o "$JNI/libtensorfold_chat.so" "$VK_OUT_DIR/libtensorfold_chat.so"
rm -f "$JNI/libtensorfold_engine.so"

# Without this file the app still works, but reads long prompts on the GPU, much slower and without a message
# (0.7.5 build 46, 26 Dec 2026).
[ -z "${HMX_SKEL:-}" ] || cp "$HMX_SKEL" "$JNI/libhmx_prefill_skel.so"
if [ ! -f "$JNI/libhmx_prefill_skel.so" ] && [ "${TF_NO_NPU:-0}" != 1 ]; then
  echo "libhmx_prefill_skel.so is missing in $JNI: set HMX_SKEL to it, or TF_NO_NPU=1 to build without the NPU" >&2
  exit 1
fi
echo "native libraries in $JNI"
