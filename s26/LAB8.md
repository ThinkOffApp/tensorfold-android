# S26 Inference Lab 8

## One cold pass

Use `adb install -r S26-Lab8.apk` over the matching lab build. Version code 20 uses com.thinkoff.tensorfold.lab and reuses Qwen4 in that package. If Android reports a signature mismatch, stop and preserve the installed application and its data.

Choose **Settings → Cold · full matrix**. Keep the phone within its operating temperature range, dry, and in the foreground. Allow extra time for 512 timed decisions, 24 warmups, eight engine resets, chat checks and MCP. The safety guard waits at severe thermal status and stops at critical status or after five minutes of continuous severe pressure. Memory pressure can skip an allocation or fail a block.

Use **Share ZIP** to return LF-Lab8-cold-profile.zip even if a check fails. The separate **Room · full matrix** uses identical settings and writes LF-Lab8-room-profile.zip. Export before repeating the same condition. Copy report supports multiple parts. Select a remote MCP server only if you want to include its discovery check.

## Controls

The schedule in MiB is 1024, 2048, 768, 1536, 1536, 768, 2048, 1024. Each visit gets a new engine, a real allocation check, chat setup, three excluded decisions and eight inputs crossed with all eight variants. A balanced rotation changes which variant sees each input first. The second visit reverses the full sequence. Each variant has 16 observations per capacity. Within a visit, cache contents carry between decisions. Filesystem cache can also carry between visits. Cold describes the phone's thermal condition.

| Bit | Enabled experiment |
|---|---|
| 1 | Project logits from the final prefill pair. A nine-token suffix uses the first causal lane of a padded final pair. If generation needs to continue past that lane, restore the prefix and replay the suffix through the usual final step. Flag that trial. |
| 2 | Skip the extra profiling fence between routed and shared work. Use two batches in the existing four-batch overlap path. Preserve shader barriers and wait before buffer reuse. |
| 4 | Extend asynchronous shared and routed work to eligible snapshot layers, scheduling resident experts first. Only confirmed picks are eligible. The stock Hexagon path already overlaps some reads. |

Variant 0 is the Lab 7 behavior and 7 enables all three. The switches apply only to the decision suffix. Shared weights, the 58-token prefix, PGO profile, expert eviction, Hexagon v81 library and ordinary chat path are held fixed. New-token counts are 16, 14, 14, 10, 9, 9, 18 and 38. Hexagon thresholds remain 18, 16 and 14 at none, light and moderate thermal pressure, or 17 when unknown.

## Interpreting a pass

Run from the repository root.

```sh
python3 s26/tools/test_profile.py
python3 s26/tools/analyze.py LF-Lab8-cold-profile.zip > cold.csv
```

The reader validates schedule, trace lengths, CRCs, cache allocations, actual dispatch, prefix reuse and activation counters. It reports paired median wall-time changes within each block versus variant 0 and in each schedule half versus the same variant at 1024 MiB. Negative deltas mean faster. Comparisons require matching input, accelerator and stable known thermal status. Check pair counts and temperature before interpreting differences. The on-phone medians are unpaired.

Block checks cover chat continuation, model labels, minimum option mass 0.10, unchanged top token, zero extra generation steps, and absolute probability and mass differences at most 0.01. These thresholds are experimental. The CSV retains failed observations for diagnosis and excludes failed blocks from paired summaries. Review connectivity, MCP and final validation separately in lab.txt.

When direct scoring is enabled, tail_us measures the output projection and tailTokens is zero. asyncLoads counts loads scheduled while a GPU submission is outstanding. It does not measure how much time overlapped. With fewer waits the routed profiler component can be zero because the combined phase includes that work. Fence and RPC times overlap other timers. Use wall_ms and native_us for total latency. The optional Termux script s26/tools/trace-lab8.sh collects a separate Perfetto trace, capped at 20 minutes or 1 GiB. Review it before sharing.

For host checks, run Zig 0.17.0 with `zig test -lc` on labplan.zig, labrow.zig, labcache.zig and labstate_test.zig inside s26/TensorFold/vulkan_m1. With ZIG, TENSORFOLD_ENGINE_DIR and QWEN_META set to absolute paths, run `sh s26/host/run8` to check 192 rendered prompts using the Qwen4 tokenizer metadata. The metadata and model weights are excluded from the repository.
