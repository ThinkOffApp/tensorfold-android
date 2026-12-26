# LocalFrontier Emmanuel Edition

S26 Android coding and agent build based on LocalFrontier. Current release notes and install checks: [Emmanuel Edition test guide](BETA35.md).

[Beta 33 · Christmas MCP release](BETA33.md) · [fork vs upstream charts](BETA-CHRISTMAS.md)

[Beta 31 · Standard agent setup and maintenance](BETA31.md)

[Beta 30 · Shell readers and MCP repair sessions](BETA30.md)

[Beta 29 · Live quick answers](BETA29.md)

[Beta 28 · Coding matrix](BETA28.md)

[Beta 27 · Short-answer matrix](BETA27.md)

[Beta 26 · Cancellation and priority decisions](BETA26.md)

[Beta 25 · More room for prompt checkpoints](BETA25.md)

[Beta 24 · Shared prompt checkpoints](BETA24.md)

[Beta 23 · 512, 1024 and 2048 MiB comparison](BETA23.md)

[Beta 22 · Expert cache sizing and adaptive decisions](BETA22.md)

[Beta 21 · Callo scheduling, reasoning and phone tests](BETA21.md)

This unofficial Android research fork is based on ThinkOffApp/tensorfold-android at fbfbb83. Its native sources under TensorFold/ are an overlay for the exact engine revision in engine-pin.json. The original Android and engine licenses, notices and trademark terms apply. The app uses a separate test package. Use your own signing identity for local testing. Changing signatures prevents in-place upgrades.

## Build from this fork

Start in the repository root. Use JDK 21, Android SDK 36, NDK r27c and Zig 0.17.1. Set ANDROID_NDK_HOME and ZIG as described in the upstream README. On Linux set NDK_HOST_TAG=linux-x86_64. Use a dedicated, clean engine checkout for the overlay.

```sh
git clone --branch android-0.6 https://github.com/ThinkOffApp/TensorFold.git ../s26-engine
export TENSORFOLD_ENGINE_DIR="$(cd ../s26-engine && pwd)"
git -C "$TENSORFOLD_ENGINE_DIR" checkout --detach a9e3f7a7b8357f000118165fce48bf8b7e7d6bed
cp -R s26/TensorFold/vulkan_m1 s26/TensorFold/zig "$TENSORFOLD_ENGINE_DIR/"
export LAB_PROFDATA="$PWD/s26/tools/lab5.profdata"
sh scripts/build-native.sh
```

Supply the upstream v81 Hexagon skeleton libhmx_prefill_skel.so in app/src/main/jniLibs/arm64-v8a before assembling. See the upstream build instructions for Hexagon tools. The stock Vulkan .so lacks the lab interfaces. Use the locally compiled library. Run `./gradlew testGithubDebugUnitTest assembleGithubDebug lintGithubDebug`. The included PGO data contains aggregate counters for the C code. Signing keys, weights, device reports and the Hexagon binary are excluded.

See [Beta 20](BETA20.md) for embedded upstream Callo, build requirements and the current benchmark. See [Beta 19](BETA19.md) for decode modes and MCP. Archived protocols include [Beta 18](BETA18.md), [Lab 17](LAB17.md) for the streams and prefetch test, [Lab 16](LAB16.md) for the hidden buffer test and [Lab 15](LAB15.md) for the cold and room benchmarks. Paths for tools and host checks are relative to s26/.
