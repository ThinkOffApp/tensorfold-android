# Lab 15 · S26+ hybrid answers and expert prediction

Update the same-signed Lab 14 app with `adb install -r S26-Lab15.apk`. Choose **Settings → Cold · Lab 15 test**. Keep the test in the foreground, then **Share ZIP**. Room remains separate. The [Lab 14](LAB14.md) engine, shared weights, Hexagon support, 2 GiB cache, admission checks and final 819 MiB trim remain in use. New policies are benchmark-only.

## Does routing earn its cost?

The mixed suite runs six policies on the same 16 requests. Separate the original ten from the six additions. Policy 5 sends explicit live UTC requests to the clock tool path, uses answer-or-defer for short static requests, and asks compact Callosum about ambiguous inputs. A successful explicit UTC call returns the timestamp directly. The model must still request the right tool. All arms omit the stale local clock from the benchmark tool prompt. GRADE distinguishes grounded timestamps and content from strict VALUE scores. The content heuristic recognizes simple final arithmetic expressions and can miss valid paraphrases. Inspect raw replies before changing defaults.

There are 96 mixed, 24 multiple-choice, eight shell and six JavaScript trials. The fourth project chains three failures in a single disposable directory and reruns all checks at the end. Each file has its own short conversation. MultiPL-E HumanEval JS adds 5, 8 and 9 for 29 checks across six problems. Answer generations have a 96-token cap, coding has 192, and every sustained trial has 512. Conditional handoffs add calls. Timing includes that work.

## Where are speculative reads useful?

Four prompts run five ways, with reversed order within each pair of blocks. All use MTP drafting and LFU. Check output fingerprints and full lengths before comparing speed. The depth-4 arm is the reference for the new policies.

| Arm | Admission |
| --- | --- |
| 0 | Depth 2 control |
| 3 | Depth 4 control |
| 6 | Up to four experts picked by both lanes |
| 7 | Up to one, two or four reads when lane overlap is 0–1, 2–3 or at least 4 |
| 8 | Depth 4 with per-layer, per-expert feedback |

Arm 8 starts fresh each response. A consumed prefetch earns two points up to three. Eviction before use costs one point down to −2. From −2 skip three predictions for that key, then try again. An intervening demand can return a suppressed key to −1. Required reads and model routing are unchanged. Skips can admit another candidate, so count actual reads and speed rather than interpreting each skip as a saving.

In the tested Q2 pack each cache entry uses 983,052 bytes. A packed read uses 987,136 bytes including alignment. All experts cost the same. The analyzer reports nominal wasted packed MiB for evicted, unused prefetches on the known pack separately from process read_bytes. Pending prefetches are unresolved. LAB_BLOCK records 64-element hidden and mixed fingerprints at layer zero to accompany the router score comparisons. The fingerprints localize differences without identifying the operation responsible.

Use the host setup from Lab 14 and run the following from the repository root.

```sh
sh s26/host/test11
"$ZIG" test s26/TensorFold/vulkan_m1/labdecode.zig
python3 -B s26/tools/analyze11.py LF-Lab15-cold-profile.zip >cold15.csv 2>cold15-report.txt
```
