#!/bin/sh
# One-shot githubDebug APK: native libs (when engine dir set) + Gradle + HMX packaging check.
#
#   sh scripts/assemble-github-debug.sh
#   sh scripts/assemble-github-debug.sh --skip-native   # Gradle only (jniLibs must already be complete)
#
set -eu
ROOT=$(unset CDPATH; cd -- "$(dirname -- "$0")/.." && pwd)
skip_native=0
while [ $# -gt 0 ]; do
  case "$1" in
    --skip-native) skip_native=1; shift ;;
    -h|--help)
      echo "usage: assemble-github-debug.sh [--skip-native]"
      exit 0 ;;
    *) echo "unknown: $1" >&2; exit 1 ;;
  esac
done

if [ "$skip_native" = 0 ]; then
  . "$ROOT/scripts/setup-android-env.sh"
  if [ -z "${TENSORFOLD_ENGINE_DIR:-}" ] && [ -f "$ROOT/../s26-engine/vulkan_m1/build_lab.sh" ]; then
    export TENSORFOLD_ENGINE_DIR="$ROOT/../s26-engine"
    if [ -f "$ROOT/s26/tools/lab5.profdata" ]; then
      export LAB_PROFDATA="${LAB_PROFDATA:-$ROOT/s26/tools/lab5.profdata}"
    fi
  elif [ -z "${TENSORFOLD_ENGINE_DIR:-}" ] && [ -f "$ROOT/s26/TensorFold/vulkan_m1/build_lab.sh" ]; then
    export TENSORFOLD_ENGINE_DIR="$ROOT/s26/TensorFold"
    export LAB_PROFDATA="${LAB_PROFDATA:-$ROOT/s26/tools/lab5.profdata}"
  fi
  if [ -n "${TENSORFOLD_ENGINE_DIR:-}" ] && [ -f "$TENSORFOLD_ENGINE_DIR/vulkan_m1/build_lab.sh" ]; then
    echo "assemble: build-native.sh (engine=$TENSORFOLD_ENGINE_DIR)"
    sh "$ROOT/scripts/build-native.sh"
  else
    echo "assemble: native build requires TENSORFOLD_ENGINE_DIR; use --skip-native only when intentionally packaging an already-built engine" >&2
    exit 1
  fi
fi

sh "$ROOT/scripts/gradlew-linux.sh" assembleGithubDebug
APK="$ROOT/app/build/outputs/apk/github/debug/app-github-debug.apk"
sh "$ROOT/scripts/verify-hmx-packaging.sh" "$APK"
sh "$ROOT/scripts/verify-engine-abi.sh" "$APK"
echo "assemble: OK $APK"
