#!/bin/sh
# Check the actual APK, including builds assembled from previously staged JNI libraries.
set -eu
apk=$1
nm=${ANDROID_NM:-llvm-nm}
dir=$(mktemp -d)
trap 'rm -f "$dir/chat.so" "$dir/vulkan.so" "$dir/chat.symbols" "$dir/vulkan.symbols" "$dir/required"; rmdir "$dir"' EXIT
for name in chat vulkan; do
    unzip -p "$apk" "lib/arm64-v8a/libtensorfold_$name.so" > "$dir/$name.so"
    "$nm" -D "$dir/$name.so" > "$dir/$name.symbols"
done
awk '$1 == "U" && $2 ~ /^tf_/ {print $2}' "$dir/chat.symbols" > "$dir/required"
test -s "$dir/required" || { echo "No engine imports found in JNI bridge" >&2; exit 1; }
awk 'NR==FNR {if ($2 == "T") exported[$3]=1; next}
     !($1 in exported) {print "Missing engine symbol " $1; bad=1}
     END {exit bad}' "$dir/vulkan.symbols" "$dir/required"
echo "Engine ABI verified"
