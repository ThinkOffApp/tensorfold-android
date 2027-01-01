# Beta 25 · More room for prompt checkpoints

Install over Beta 24 with `adb install -r S26-Beta25.apk`. The test package keeps its model files and preferences. For normal chat on SM8850 select Fast mode, Qwen4 and Expert cache **0** (automatic). Settings → Diagnostics & About → Diagnostics → **Do the test** runs a fixed configuration regardless of the normal chat override. Keep the app open and share the Beta 25 results ZIP.

## Memory policy

Automatic mode on this path uses 512 MiB for hot experts (546 packed slots) and permits up to 512 MiB of saved chat state. The pool grows on demand, holds at most eight entries, and evicts the least recently used entries before allocating. Its limit includes the saved buffers, token arrays and entry metadata. A failed save leaves generation running. A manual expert setting takes precedence. For example, 768 MiB leaves 256 MiB for shared checkpoints. At 1024 MiB or higher the engine keeps one checkpoint up to 96 MiB.

The pool lives in RAM and disappears with the engine. Callo retains two separate decision buffers. Its scratch copy of live chat, the running model, driver allocations and other app memory are also outside the pool. A pressure trim clears the pool and limits it to one entry up to 96 MiB for the remaining lifetime of that engine. In normal chat the app can reset the engine if pressure persists.

The engine first checks for an exact extension of the live conversation. Otherwise it uses the longest matching saved prefix, including a check of the next token consumed by MTP. On a miss, eligible prompts of 272 tokens or more save one checkpoint using the [Beta 24 boundary and state](BETA24.md). Distinct suffixes can share it. Edits before that boundary invalidate the match.

## How to interpret the test

Checks 1–39 repeat the existing Callo, code and answer measurements at 512 MiB. Check 40 repeats the eight paired prefix comparisons with interruption, early edits and follow-ups. The trace distinguishes live reuse from a detached checkpoint. Exact answer agreement and task correctness are scored separately.

Check 41 runs two blocks with opposite arm order. Each arm visits three distinct service logs, then asks a different question about each log in the same order. The first request uses a single slot to discard older entries and create a fresh starting point for both arms. The multi-entry arm then expands. Both arms use the same 512 MiB expert cache and 96-token reply limit. The expected repeat counts are six hits with the pool and zero with one slot. Compare all 12 request times per policy, including creation, as well as repeat time to first token. Smaller expert caches can slow unrelated prompts and decoding. This comparison isolates pool capacity at 512 MiB. A comparison against earlier 1024 MiB runs is observational.

Check 42 fills the pool until eviction, revisits the newest entry, invokes the native trim and verifies zero retained entries and the reduced limit on the next request. Released bytes measure allocations freed by the pool. Android may reclaim physical pages later.

Run `python3 s26/tools/answer25.py path/to/results.zip` to check the ZIP. Each request in prefill.txt has LAB_ALLOC and LAB_POOL records with expert slots, shared bytes, decision bytes, temporary chat bytes, save and restore times, and cumulative eviction count. Buffer totals estimate memory from request-level observations. Use sampled PSS for process memory. Host checks can run with `zig test -lc s26/TensorFold/vulkan_m1/check_shared.zig`.
