# Lab 11 on the S26+

Install S26-Lab11.1.apk over Lab 10 or 11 with `adb install -r S26-Lab11.1.apk`. The test package is com.thinkoff.tensorfold.lab, version code 24. Keep the existing app and model files. The same signing key is required for an in-place update.

Choose **Settings → Room · Lab 11 test** and keep the test in the foreground. When it finishes, use **Share ZIP** to save LF-Lab11-room-profile.zip. The cold button uses the same tests and a separate output. A single room pass is sufficient for initial debugging. If a check fails, keep the ZIP. Lab 11.1 checks memory separately after verifying model file sizes. It samples once per second for up to 45 seconds and requires three consecutive qualifying samples. A low-memory flag, pressure callback or insufficient available RAM restarts the count.

On SM8850 phones with at least 10 GiB visible RAM and the expected 10,360,983,552-byte packed file, the experimental startup minimum is 2,048 MiB plus the larger of 1,536 MiB and Android’s low threshold plus 1,280 MiB. The minimum is normally 3,584 MiB. Other configurations retain the original 2,200 MiB reserve or the low threshold plus 1,536 MiB, whichever is higher. These estimates cannot guarantee that Android will complete the allocation. Startup samples are logged as ADMISSION. The runtime floor is unchanged at the larger of 896 MiB and the low threshold plus 384 MiB. Real pressure stops the pass and resets the engine. There is no cache size sweep.

## Decision quality

One engine uses the installed Qwen4 BF16 model, the packed Q2 experts, a fixed 2,048 MiB expert budget and per-token credit. The lab checks chat reuse and three model-driven authenticated loopback MCP calls. A selected external server only receives discovery.

The 24 requests contain the eight previous cases and 16 new examples, with eight each for direct answers, main-model handoff and live tools. Correct labels are separate from model input. The runner tests the previous prompt once, then the [Callosum question layout](https://github.com/peculiar-ragdoll/callosum) and a compact prompt with three cyclic A/B/C assignments each. The full layout uses the original classifier instruction, Input, Question, Options and reply cue. Compact moves the question and options into the cached prefix. Both use the same native option scoring and Qwen4 template with thinking off. A fresh warmup precedes each group. The two candidates see the same input order per rotation. All routing calls keep the separate final scoring step. Thermal dispatch still selects the prefill backend.

Use the compact prompt in the initial A/B/C order for the live trial. Treat raw handoff accuracy on the three previous failures and five additional complex cases as the first quality check. Compare the other two label orders to detect letter bias. Report raw and final accuracy separately for all three classes. The 168 scored rows cover 24 distinct prompts. Repeated label orders are sensitivity checks, not additional independent examples.

The experimental guard delegates to main if the model starts with anything other than the winning literal A/B/C token, requires extra decoding, has less than 0.50 label mass, has a winning conditional score below 0.65 or a lead below 0.25. These thresholds are uncalibrated. A main-model fallback does not count as a raw correct handoff.

Three separate live cases test arithmetic, multi-step arithmetic and a UTC lookup. The direct and main paths use the same weight files and different reply budgets (12 and 96 tokens). Only the fixed time request may invoke the loopback tool. A wrong tool route is suppressed. No routing shortcut is enabled in normal chat. Structural success can coexist with bad routing or an incorrect live answer.

## Numerical probes

Two passes in opposite order compare four paths on the original 38-token server example, 17-token arithmetic and 15-token UTC requests. Probe 0 uses HMX prefill plus a separate Vulkan step, 1 uses HMX prefill through the last token, 2 and 3 repeat with Vulkan prefill. The head is Vulkan throughout. The diagnostic cutoff is fixed at 14 for HMX and 240 for Vulkan. These 24 probes are excluded from routing timings.

The engine exports fingerprints at 40 main layers. The 38-token case records both real lanes of the final pair. The odd suffixes record only the real last lane, skipping causal padding. The runner verifies the count and coverage of all 1,280 layer records. The analyzer distinguishes a change in ordered picks from a change in expert membership, reports the first difference per stage, and retains the 0.01 score and mass limits. Fingerprints locate observed differences at these boundaries. Determining the exact instruction responsible may need additional experiments.

## Partial release

The final drill checks a warm decision and chat state, then frees one dedicated 819 MiB upper weight buffer under the engine lock. It first checks worker completion and pin state, verifies the descriptor references and waits for device idle. It rebinds the inactive upper read-only bindings to the retained lower weight buffer before releasing the original allocation. It removes upper slot mappings and rebuilds the LRU over the remaining 1,092 slots. Shared scales stay allocated. Repeating the request to release must return zero. No full reset is allowed between pre-trim and post-trim checks.

Two subsequent Hexagon-assisted decisions must reuse the prefix and reproduce the original scores. The chat must preserve prefix reuse and return the same continuation. The report checks Vulkan allocation bytes, samples Android memory immediately and after 500 ms, and records elapsed times. The process PSS change may differ from the allocation size. The partial release lasts until engine teardown at the end of this pass. Normal chat keeps its existing full-reset policy for critical pressure pending hardware verification.

## Reproduce

Run from the repository root using the [build environment](README.md). Supply QWEN_META with the Qwen4 tokenizer and template metadata. The Linux trim test uses the NDK Vulkan headers and a mock Vulkan API.

```sh
sh s26/host/test11
sh s26/host/test-trim11
sh s26/host/run11
python3 -B s26/tools/analyze11.py LF-Lab11-room-profile.zip > room11.csv
```

The first command exercises the Java runner with a synthetic engine, then checks the analyzer and six negative fixtures. The tokenizer check uses the checked-in matrix generated by Requests11.java. Regenerate it with the app's compiled Java classes and app/libs/json.jar on the class path. The analyzer reports to stderr and rejects incomplete archives for aggregate results. Keep the raw files for diagnosis. Numeric kinds 0 through 5 denote routing warmup, scored routing, live routing, probe warmup, layer probe and recovery. Routes 0, 1 and 2 mean direct, main and live tool.
