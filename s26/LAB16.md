# Lab 16 · S26+ hidden buffer test

Install over the matching Lab 15 package with `adb install -r S26-Lab16.apk`. Open **Settings → Hidden buffer test · Lab 16**, keep the screen open and choose **Share ZIP** when it finishes. Reopen the archive through **Share hidden**. Another hidden run replaces the previous hidden report. The cold and room buttons still run the separate Lab 15 protocol and keep their existing files. The hidden test never contacts an MCP server.

## Question

Why can changing the prefill path affect just blocks 96–127 of the first layer's hidden vector, then alter later expert choices? Each real token has four contiguous streams of 2,048 BF16 values, or 32 blocks per stream. A different 128-byte fingerprint means at least one of 64 values changed. It gives no magnitude. The probe reads the residual after attention writeback and before the first expert computation.

The active shader `hc_wb_norm_m2.comp` and its BF16 helpers implement the following operation for each stream s and feature j. The four learned gates share one projected attention branch.

```text
delta[s,j] = BF16(branch[j] * gate[s])
after[s,j] = BF16(before[s,j] + delta[s,j])
```

The CPU repeats both round-to-nearest-even operations from the captured operands. It checks 3,932,160 results across a complete run. These values are correlated. Count each original prompt once when discussing outcomes. A matching calculation tests the write itself and leaves the accuracy of its operands open.

## What runs

The suite reuses Qwen4 weights, MTP pair layout, Hexagon v81, 2 GiB expert cache, token credit, 96-token request cap, one engine and the existing thermal and memory guards. It scores the first answer position at depth zero. Original controls must also finish at depth zero. There are two setup chat requests, six prefix warmups and 392 probes. Run order reverses on the second pass within the same session. The HMX reference always runs first within each group. No speed claims should come from these instrumented timings.

| Case | Saved prefix | Real suffix | Last real positions, zero based | Padding on direct read |
| --- | ---: | ---: | --- | --- |
| 7 | 58 | 38 | 94 and 95 | None |
| 9 | 75 | 17 | 91 | One unused lane |
| 14 | 75 | 15 | 89 | One unused lane |

Calibration 0 is the original request. Calibrations 1–3 replace only the final real token with Qwen4 IDs 32, 16 and 10000, corresponding to A, 1 and a leading space followed by maintain. These are numerical checks. Exclude them from accuracy statistics. The reader checks that the last embedding matches across contexts for each calibration, differs across the four endings, and leaves case 7's preceding token unchanged.

| Arms | Controlled comparison | Evidence |
| --- | --- | --- |
| 0–3 and 4–7 | Lab 15 paths without and with detailed capture. In order, HMX history with Vulkan finish, HMX direct, Vulkan history with Vulkan finish, Vulkan direct. Arms 0–3 use the original prompts only. | Compare each path to its own instrumented copy. Compare 4 to 6 for earlier history with the same final Vulkan step. |
| 19, 5 and 18 | HMX direct reference, repeat, then the same computation with extra GPU kernels and waits whose outputs are discarded. Order of 5 and 18 reverses. | Detect sensitivity to measurement or synchronization. |
| 10 and 11 | Replace only the unused future token on odd suffixes. Compare with 5 and 7. | Real lanes must be invariant to padding. |
| 9 | Run the first layer of the entire suffix on Vulkan and resume HMX from layer 1. | Compare layer zero to 7 and later behavior to 5 and 7. This changes the whole first layer, including its expert path. |
| Eight projection combinations | Hold earlier rows fixed. For the last layer-zero pair, independently select the QKV, Z and output projections from HMX or Vulkan. | Compare one bit at a time. All eight arms execute the same extra dispatches and waits. |

For the projection matrix the three bits have weights 1, 2 and 4 for QKV, Z and output. Set bits select Vulkan. Masks 0 through 7 map to arms **18, 12, 13, 14, 8, 15, 16, 17**. The script reports four paired comparisons per projection per group and lane. To isolate output projection, require identical recurrence fingerprints in each pair. To isolate QKV or Z, require identical input mix and identical unaffected projection hashes. Arm 17 still uses the batched recurrence and A/B path. Check these fingerprints before attributing a residual difference to the recurrence.

## How to decide

1. **Check coverage first.** Expect one engine, zero fallback, 392 probes, 1,920 stream rows and 128 matched control comparisons. A control difference is a finding. A missing row invalidates the comparison. Inspect reverse-order comparisons separately. If capture or extra waits change outputs, first investigate synchronization and snapshot lifetime.
2. **Check addressing and causality.** Verify the replicated input and correct row, lane and gate stride. If padding changes a real lane, isolate causal masking, recurrent bank selection and the final read index. Keep the split finish for odd requests until fixed.
3. **Check the write.** A nonfinite value or disagreement with the CPU demands a review of gate capture, the branch, rounding and writeback before tuning expert prediction. The pair path saves the gates and attention mix before the MLP reuses them. The batched path already has separate storage.
4. **Distinguish suppression from a missing write.** If the CPU matches, use gate magnitudes, zero products and nonzero increments lost on addition. If these explain three quiet streams, preserve the learned gates. Never force uniform updates or overwrite stream four. If inputs and gates match but recurrence already differs, trace the earlier state and projection inputs.
5. **Judge the effect on decisions.** Follow changed blocks through the router, top-eight expert sets, answer probabilities, total option mass and winner. Flag absolute changes above 0.01 in an option probability or total option mass on original prompts. Check whether a single projection consistently reduces the difference to the intended reference. Confirm any promising workaround separately without shadow dispatches and on held-out prompts before changing defaults. Neither backend alone establishes numerical truth.

## Inspect the ZIP

The report includes `prefill.txt`, expert references, timings and memory counters. Hidden and branch tensors stay on device. Per-stream stats and hashes accompany the existing router scores. The CPU buffer holds two input lanes and two reference lanes, about 64 KiB. No extra model is loaded.

```sh
"$ZIG" test s26/TensorFold/vulkan_m1/labhidden.zig
python3 -B s26/tools/test_hidden16.py
python3 -B s26/tools/hidden16.py LF-Lab16-hidden-profile.zip --streams streams.csv > contrasts.csv
```

Use the same reader without `--streams` on a Lab 15 profile to recover the original comparisons. In the contrast CSV, `blocks0` through `blocks3` count differing blocks per stream. Layer numbers start at zero. Blank first-difference fields mean a match. Final probabilities repeat on both lanes of case 7. Score the decision only once, on lane 1 for case 7 and lane 0 otherwise.

In the streams CSV, `touched` counts actual changes from the input. `zeroProduct` counts increments equal to zero after BF16 multiplication. `roundedAway` counts nonzero increments whose sum rounded back to the original bits. `mismatch` counts finite results that disagree with the CPU. `bad` counts nonfinite comparisons. `changed`, `maxAbs` and `rms` compare with the same case, ending, order and lane in arm 19. A reference-relative change is independent of whether the CPU agrees with the write.
