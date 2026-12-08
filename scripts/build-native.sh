#!/bin/sh
set -eu
: "${TENSORFOLD_ENGINE_DIR:?Set the pinned engine checkout/overlay directory}"
: "${ANDROID_NDK_HOME:?Set Android NDK directory}"
: "${ZIG:?Set Zig 0.17.0 executable}"
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT="$ROOT/.native"
mkdir -p "$OUT" "$ROOT/app/src/main/jniLibs/arm64-v8a"
HOST=${NDK_HOST_TAG:-darwin-x86_64}
TOOL="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST"
SYS="$TOOL/sysroot"
LIB="$SYS/usr/lib/aarch64-linux-android/28"
cat > "$OUT/libc.txt" <<EOF
include_dir=$SYS/usr/include
sys_include_dir=$SYS/usr/include/aarch64-linux-android
crt_dir=$LIB
msvc_lib_dir=
kernel32_lib_dir=
gcc_dir=
darwin_sdk_dir=
cc_dir=$LIB
EOF
cd "$TENSORFOLD_ENGINE_DIR"
"$TOOL/bin/aarch64-linux-android28-clang" -O3 -fPIC -c android-vulkan-bridge.c -o "$OUT/vulkan-bridge.o"
"$ZIG" build-lib -dynamic --name tensorfold_engine -O ReleaseFast -lc "$OUT/vulkan-bridge.o" -lvulkan -lm -target aarch64-linux-android --libc "$OUT/libc.txt" -L "$LIB" -femit-bin="$OUT/libtensorfold_engine.so" --dep core --dep hybrid_graph --dep hybrid_ngram --dep sys --dep tokenizer --dep template -Mroot=zig/cpu_android_chat.zig --dep bf16_round --dep sys --dep profile --dep save_guard --dep checkpoint_config -Mcore=zig/src/core/root.zig --dep checkpoint_eos -Mtokenizer=zig/src/core/tokenizer/tokenizer.zig -Mcheckpoint_eos=zig/src/core/tokenizer/eos.zig --dep sys -Mtemplate=zig/src/core/template/template.zig -Mbf16_round=zig/src/core/bf16_round.zig -Msys=zig/src/platform/sys.zig -Mprofile=zig/src/core/profile.zig -Msave_guard=zig/src/core/save_guard.zig -Mcheckpoint_config=zig/src/core/checkpoint_config.zig -Mhybrid_graph=zig/src/families/flashnext/forward_graph.zig -Mhybrid_ngram=zig/src/families/flashnext/ngram_geometry.zig

"$TOOL/bin/aarch64-linux-android28-clang" -O2 -fPIC -shared "$ROOT/app/src/main/cpp/chat_jni.c" -L "$OUT" -ltensorfold_engine -Wl,-soname,libtensorfold_chat.so -o "$OUT/libtensorfold_chat.so"
cp "$OUT/libtensorfold_engine.so" "$OUT/libtensorfold_chat.so" "$ROOT/app/src/main/jniLibs/arm64-v8a/"
