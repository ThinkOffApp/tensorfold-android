# Lab 17 · Residual stores and expert prefetch

Install the matching signed update with `adb install -r S26-Lab17.apk`. Choose **Settings → Streams and prefetch · Lab 17**. Keep the screen open and use **Share ZIP**. Reopen the report with **Share Lab 17**. The next Lab 17 run replaces this report. The older tests retain separate files.

This run keeps Qwen4, Hexagon prefill, MTP drafting, the 2 GiB cache, LFU, depth-four prefetch and a 256-token cap fixed. It requires one engine initialization. Cache contents carry over, while feedback starts fresh for each response. Prompt reuse is disabled. The test uses local article prompts and never calls a remote tool. There is no QKV precision experiment.

## Eight diagnostic generations

For four prompts, compare the normal and conditional stores in both orders across prompts. Capture both physically executed MTP lanes, including drafts that may later be rejected. Take three snapshots per layer during pair decode in otherwise idle prefill storage. Compare the pre-attention residual after any PLE update with the post-attention residual, then compare the post-attention residual with the post-MoE residual. Per stream, record the sample count, wholly unchanged vectors, identical BF16 values and a rolling hash of the resulting vectors. Only aggregate statistics and hashes leave the phone.

The two shaders still calculate each result. When enabled, the store is skipped only if the 16 result bits equal the old bits. This retains signed-zero differences and uses no gate threshold. Equal-value counts bound logical stores that could be avoided. GPU transactions, branch costs and bus traffic require separate measurements. The comparison runs in the same compiled shader with an explicit switch. An inactive stream can still require normalization and mixing.

## Thirty-two timing generations

Run the four arms on each of eight prompts. Every arm occupies every position twice. Each ordered pair of different arms occurs twice within blocks. Timed generations have no census snapshots. Arms 12 and 13 are the trace versions of 8 and 10.

| Arm | Candidate order | Conditional stores |
| --- | --- | --- |
| 8 | Existing feedback policy | Off |
| 9 | Ranked with feedback | Off |
| 10 | Existing feedback policy | On |
| 11 | Ranked with feedback | On |

The ranked policy takes the same union of two predicted top-eight lists. In each lane it adds (8 − zero-based rank) / 8 and the candidate's distance above eighth place divided by the top-to-eighth span, floored at 0.000001. Scores sum across lanes. Stable ties retain the original order. The feedback filter and four-read ceiling still apply. The policy never changes actual expert selection. Reordered counts refer to candidate lists before filtering. All experts in this fixed pack have the same storage cost.

## Interpreting a run

Check for 40 complete generations, four matching census pairs, 2,560 trace rows, unchanged output fingerprints within each prompt, a single engine, active Hexagon and zero fallback. The analyzer rejects invalid runs. Compare pooled decode rates, paired speed ratios, unused evictions, misses, and process read bytes. Unresolved reads are pending. Credit means a prefetched copy was consumed before eviction. This does not measure next-layer precision directly. A larger hit fraction alone does not justify a new default. Review thermal status and repeat under comparable conditions before adopting small gains.

Build with the [fork instructions](README.md), including the shaders directory. Recompile the shaders when applying this overlay to a previous build. Run the following from the repository root.

```sh
"$ZIG" test s26/TensorFold/vulkan_m1/lab17.zig
python3 -B s26/tools/test_streams17.py
python3 -B s26/tools/streams17.py LF-Lab17-streams-profile.zip --streams residuals.csv > trials.csv
```
