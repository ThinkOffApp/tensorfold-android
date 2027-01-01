# LocalFrontier Lab 7 · S26+ cache sweep

Install over Lab 6 with `adb install -r LocalFrontier-Lab7.apk`. The package is `com.thinkoff.tensorfold.lab`, version code 19. This update reuses the installed Qwen4 files and keeps the previous debug signing identity. Leave the app data in place.

## One short run

In Settings, choose **Do the test · room temperature**. Keep the app in the foreground. Allow about four to five minutes, based on Lab 6 timings. Safety pauses, packing, downloads and device conditions can extend that estimate. Use **Share ZIP** at the end. The optional **Cold · short cache test** uses identical parameters and saves a separate report. The two files are named LF-Lab7-room-profile.zip and LF-Lab7-cold-profile.zip. Copy report is also available. Repeating a condition replaces its Lab 7 report.

The lab checks authenticated loopback MCP, the real model tool round trip, and an uninterrupted two-turn chat. Any selected remote server still gets a discovery check. The app then runs eight blocks at 1024, 2048, 768, 1536, 1536, 768, 2048 and 1024 MiB. The two visits to each size occupy opposite positions in the schedule. Android can retain filesystem pages across blocks.

Each block releases the native engine, requests a real cache allocation and checks its size. It starts a chat, runs three preparation decisions and times twelve decisions, then checks chat continuation and prefix reuse. The 96 scored decisions include short repeats and longer examples. Every block uses the same inputs in the same order. Timing excludes startup, the chat and warmup. All request records remain in the export. The engine can restart internally nine times in total including the initial MCP run. No app restart or persistent cache settings change is needed.

| Cache MiB | Expected Qwen4 Q2 slots |
|---:|---:|
| 768 | 819 |
| 1024 | 1092 |
| 1536 | 1638 |
| 2048 | 2184 |

The Lab 6 C profile-guided binary, Hexagon v81 skeleton and JNI bridge are unchanged. Expert eviction uses LFU with 98% retention, two tail prefetch candidates, no next-layer predictions and no extra protected slots. Short decision dispatch uses the number of new tokens after the 58-token prefix. The threshold is 18 for no reported pressure, 16 for light, 14 for moderate, and 17 when Android status is unavailable. At or above the threshold the engine requests Hexagon HMX for eligible prefill. Other decision work, including final scoring, still uses Vulkan. Ordinary chat and MTP keep their existing behavior. The no-pressure crossover between 17 and 24 tokens and the mixed light-pressure results warrant further testing. The thresholds are provisional.

At severe thermal pressure the test waits for recovery. Critical pressure or an extended pause stops the run. Blocks can be skipped if available memory after reset is below the requested cache plus 2200 MiB or Android reports low memory. The harness also checks for low memory between calls. A skipped size has no measured performance result. Stop or an interrupted run can leave partial data. The older original-prompt neutral classification issue was outside this shorter workload.

## Analysis and checks

Run `python3 tools/analyze.py LF-Lab7-room-profile.zip > room.csv` and process any cold file separately. The script validates binary frame counts, CRC, route and allocations and reports paired median changes from 1024 MiB, matching input, schedule half, stable Android thermal state and backend. Look at the pair counts. A difference in pooled medians can reflect thermal state. Memory samples, process read counters, Vulkan waits and Hexagon RPC timings are in the ZIP. Wait times overlap the measured phases. Missing kernel counters are left blank. Run `python3 tools/test_profile.py` to exercise the reader with synthetic fixtures. Optional Android system tracing uses `bash tools/trace-lab7.sh` from paired Termux ADB and produces a separate file.

The same Lab 6 timings used to select the policy favored the new dispatch in 100 of 107 stable pairs versus 75 for the previous automatic rule. These are retrospective selections, not new device measurements. Test the cache sweep before choosing a default. A future experiment could compute the decision logits from the final prefill hidden state and avoid the separate final one- or two-token step. Verify BF16 scores, option mass, chat restoration and both even and odd suffix lengths before judging speed.

## Source overlay

Apply android/ over ThinkOffApp/tensorfold-android fbfbb83b203e6cefa03929c35642411a9bd695fc and TensorFold/ over ThinkOffApp/TensorFold a9e3f7a7b8357f000118165fce48bf8b7e7d6bed. Use JDK 21, SDK 36, NDK r27c, Zig 0.17.0 and the upstream README environment. Set TENSORFOLD_ENGINE_DIR to the engine checkout, ANDROID_NDK_HOME and ZIG to the NDK and Zig executable, NDK_HOST_TAG to linux-x86_64 on Linux, and LAB_PROFDATA to the absolute path of tools/lab5.profdata. Run sh scripts/build-native.sh in the Android checkout. Include the same upstream v81 libhmx_prefill_skel.so in app/src/main/jniLibs/arm64-v8a. Run ./gradlew testGithubDebugUnitTest assembleGithubDebug lintGithubDebug. The source overlay includes test-only org.json and no signing keys or model weights.
