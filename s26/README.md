# LocalFrontier Emmanuel Edition

This fork adds coding and agent tools to LocalFrontier for Android. Start with the [Beta 35 setup guide](BETA35.md) or review the [Galaxy S26+ results](../README.md#performance-figures).

For Galaxy A57 testing, check the [model results and known limitations](../docs/a57-validation.md) before running inference.

## Build from this fork

Follow [Build from Source](../README.md#build-from-source) from the repository root. Use the engine fork and commit in [engine-pin.json](../engine-pin.json). The build checks that revision. The pinned engine already includes the lab changes, so leave the archived sources under `s26/TensorFold/` out of the checkout.

Use JDK 21, Android SDK 36, NDK r27c and Zig 0.17.1. On Linux, set `NDK_HOST_TAG=linux-x86_64`. The packaging check for SM8850 requires the v81 Hexagon library at `app/src/main/jniLibs/arm64-v8a/libhmx_prefill_skel.so`.

After building the native libraries, run the host checks and assemble the debug APK.

```sh
./gradlew testGithubDebugUnitTest assembleGithubDebug lintGithubDebug
sh scripts/verify-engine-abi.sh app/build/outputs/apk/github/debug/app-github-debug.apk
```

The ABI check compares the JNI bridge imports with the packaged engine exports. Set `ANDROID_NM` to the NDK’s `llvm-nm` if needed. The lab package is `com.thinkoff.tensorfold.lab`. Keep the same signing key for in-place upgrades. The repository includes aggregate C profiling counters for compiler optimization. Supply your own signing key, model weights and Hexagon binary. The original licenses, notices and trademark terms apply.

## Earlier releases

[Beta 34](BETA34.md)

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

[Beta 20](BETA20.md) covers Callo and the earlier build requirements. [Beta 19](BETA19.md) covers decoding and MCP. Older protocols include [Beta 18](BETA18.md), [Lab 17](LAB17.md) on streams and prefetching, [Lab 16](LAB16.md) on hidden buffers and [Lab 15](LAB15.md) on cold starts and room benchmarks. Paths in those protocols are relative to `s26/`.
