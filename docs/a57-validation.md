# Galaxy A57 validation

**27 December 2026 · development builds only** · [Release tracker](https://github.com/brianreborn/tensorfold-android/issues/6)

Both phones reported Xclipse 550. Keep GPU validation enabled. A successful startup check answers one short question. It says little about long prompts, repeated loads or tool use. The published [Beta 35 results](../s26/BETA35.md#test-limits) predate this work. The development APK still displays that version, so record the revisions.

| Model | Evidence | Decision |
| --- | --- | --- |
| LFM3-1.7B | On the first A57, app 3f04188 with engine 0614e046 passed the reply and Copy test in 57.258 s. A later code request timed out after 240 s with no final answer saved. | Short chat worked once. Repeat on the current pin before recommending it. |
| MiniCPM5-2B | On the second A57, the standalone engine answered Helsinki once and failed on replay. The current engine produced punctuation on a coding prompt. The phone was locked for the first UI attempt. See the follow-up below. | [Unreliable output, #18](https://github.com/brianreborn/tensorfold-android/issues/18). Stop longer runs on failure. |
| MiniCPM5-15B | On the first A57, app def26e3 with tests 253c437 and engine f32824a4a passed the GPU check, replied with orange and exposed Copy. The test took 401.519 s. | [First word took 391.7 s, #19](https://github.com/brianreborn/tensorfold-android/issues/19). Keep 15B out of stress loops. |

## Follow-up with both displays awake

The first A57 passed the pinned LFM3 reply and Copy case again in 59.755 seconds. The second A57 passed the short MiniCPM5-2B GPU check, then returned `VkSubmitFailed` during the longer app request. The display guard timed out, the accessibility window disappeared and instrumentation reported a system crash. ADB went offline. The available evidence does not establish a full reboot or its cause. **Suspend 2B stress runs pending recovery and diagnostics.**

Before that failure, all six standalone 2B runs answered Helsinki and generated identical correct Python for the same 37 input tokens. Each output passed the 21,845-case grader. Single-run decode rates were 5.80 tokens/s on the pin, 5.54 on the experimental default, and 4.30, 4.84, 5.20 and 5.36 with 1, 2, 4 and 8 layers per submission respectively. These runs show no reason to promote a batching change. Power state and prompt length both need separate controls. See [#18](https://github.com/brianreborn/tensorfold-android/issues/18).

## What the fixes establish

- **Batched Q8 prefill.** With the same LFM3 weights and 24 input IDs, the fourth row in each group of four had relative L2 error 0.975233. Keeping the reduction uniform reduced that error to 0.00001288. The CPU reference used the captured activation, so this isolates one projection in layer zero. See the [engine check](https://github.com/brianreborn/TensorFold/blob/0614e046094da881d98c9cc4e707f69d0c7dc06a/vulkan_m1/check_dense_projection.py).
- **15B decode.** With 1,649 expert slots and the same 26-token prompt, the older decode shader produced punctuation. Keeping both row reductions uniform produced Helsinki. The shader still guards the final store. During the app test, the process read counter reached 383 GB including startup and validation. The prompt estimate was 1,251 tokens. Measuring each phase separately is the next step.
- **2B synchronization.** With identical 37 prompt IDs, normal submission produced invalid output at 5.16 tokens/s. Waiting after every dispatch produced valid Python at 0.72 tokens/s. The inspected function passed 21,845 lists of lengths zero through seven over four integers, preserving order and input. This diagnostic ignores intermediate submission errors. It remains experimental. The two speeds describe different outputs and cannot establish a performance gain.

## Device coverage

On the first phone, 17 instrumentation checks passed with no skips. These covered six chat and accessibility cases, six storage contracts, four transfers and one GPU identity check. The 15B reply and Copy test ran separately. The NewTermux project test also passed in 41.461 s. It scripts discovery, edits, approvals, directory changes, test execution and composer interactions. It cannot establish whether a model independently chooses those actions. See [tool replay #17](https://github.com/brianreborn/tensorfold-android/issues/17) and [Qwen4 validation](qwen4-validation.md).

For a configured, unlocked test phone, run the [accessibility checks](../README.md#device-tests) first. Select the installed model before requesting inference. Use a fresh chat. The reply test checks for a substring in a new visible assistant bubble and long-presses for Copy. The approval detector checks for both **Allow once** and **Deny once**. It still needs a live replay. A pending approval requires separate review. The harness does not grant it. Run the scripted project test separately with NewTermux configured.

```sh
sh scripts/test-accessibility-e2e.sh SERIAL
sh scripts/test-accessibility-e2e.sh SERIAL LFM3-1.7B orange 300
sh scripts/test-coding-project.sh SERIAL 1
```

Record the device, model, app and engine revisions, GPU check result, timings and test counts. Keep logs private. A failed GPU check ends inference testing for that model. Leave **Try anyway** off. A locked display, a pending approval and a bad generated answer each need a separate diagnosis.
