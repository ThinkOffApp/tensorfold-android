#!/bin/sh
# Zip-based NDK unpack leaves symlink targets as one-line text files. Repair them.
: "${ANDROID_NDK_HOME:?}"
HOST=${NDK_HOST_TAG:-linux-x86_64}
BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST/bin"
[ -d "$BIN" ] || { echo "missing $BIN" >&2; exit 1; }

SH='#!/usr/bin/env bash'
exec_target() {
  name=$1
  binary=$2
  argv0=${3:-$name}
  {
    printf '%s\n' "$SH" 'd=$(dirname "$0")'
    printf 'exec -a %s "$d/%s" "$@"\n' "$argv0" "$binary"
  } >"$BIN/$name"
  chmod +x "$BIN/$name"
}

plain_wrap() {
  name=$1
  target=$2
  {
    printf '%s\n' "$SH" 'd=$(dirname "$0")'
    printf 'exec "$d/%s" "$@"\n' "$target"
  } >"$BIN/$name"
  chmod +x "$BIN/$name"
}

plain_wrap clang clang-18
{
  printf '%s\n' "$SH" 'd=$(dirname "$0")' 'exec "$d/clang-18" --driver-mode=g++ "$@"'
} >"$BIN/clang++"
chmod +x "$BIN/clang++"

exec_target ld lld ld.lld
exec_target ld.lld lld ld.lld
exec_target ld64.lld lld ld64.lld
exec_target lld-link lld lld-link
exec_target wasm-ld lld wasm-ld
exec_target llvm-addr2line llvm-symbolizer llvm-addr2line
exec_target llvm-dlltool llvm-ar llvm-dlltool
exec_target llvm-lib llvm-ar llvm-lib
exec_target llvm-ranlib llvm-ar llvm-ranlib
exec_target llvm-readelf llvm-readobj llvm-readelf
exec_target llvm-strip llvm-objcopy llvm-strip
exec_target llvm-windres llvm-rc llvm-windres
echo "repaired NDK symlink stubs under $BIN"