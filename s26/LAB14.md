# Lab 14 · S26+ task completion and decode

Install over Lab 13 with `adb install -r S26-Lab14.apk`. Use **Settings → Cold · Lab 14 test** and keep the screen open. Share the profile ZIP even on a partial pass. Room produces an independent file. The 22 phases keep the [Lab 13](LAB13.md) weights, dual checkpoints, Hexagon, fixed 2 GiB cache, 80 storage trials and final 819 MiB trim drill. A real pressure event stops the run. These experiments do not enable automatic routing in everyday chat.

## Interpreting the task results

The 83 end-to-end trials use fresh requests, one loaded engine and rotating policy order. A VALUE record includes all inference, tool and fallback time inside a task. The benchmark uses the LocalFrontier prompt, parser and engine headlessly with a single executable fixture. It excludes the UI, approval latency, personal history and network services. No phone action is executed. The controls share model files and answer limits. Prompt contents and call counts can differ as part of a policy. The scores measure these specific tasks. They cannot estimate the user's traffic mix.

| Suite | Arms in report order | Cap per generated reply |
| --- | --- | --- |
| 0 · 10 mixed tasks | Full agent, short rule, full Callosum, compact with recheck, answer-or-defer | 96 |
| 1 · 12 explicit A/B/C questions | Chat, System One option scoring with chat fallback | 96 |
| 2 · 3 shell repairs | Multi-turn chat, System One with chat fallback | 96 |
| 3 · 3 HumanEval JS functions | One attempt each | 192 |

The old live checks now allow 96 tokens on all routes. A constrained option score returns a label using the existing bounded decision path. Its internal scoring budget is distinct from a generated reply. The short-text arm uses ordinary same-weight generation with a handoff instruction. Count only correct, single-inference, no-tool completions as successful one-shot answers. The router followed by a generation never gets this credit. Each time lookup must issue a valid call and return the timestamp supplied by the authenticated loopback server. Only the model sees the prompt. Reference answers are used for grading.

Check correctness and total elapsed time per success first. Compare full and compact on mutually correct pairs, then compare both to the full agent and cheap rule. The break-even budget subtracts downstream time from control time holding downstream work fixed. A negative budget means eliminating all decision latency would still lose on that subset. Read the raw records for tool attempts, handoffs and failures. A small pilot can reject a bad strategy but cannot establish general superiority. Repeat with new tasks before adopting defaults.

The shell fixture runs actual shell arithmetic and configuration checks against disposable private files. Only three predefined edits per task are available. The next turn includes the command result and offers finish, revert or recheck. No generated command text is executed. The final grade requires both completion and a passing check.

The coding sample uses [MultiPL-E humaneval-js](https://huggingface.co/datasets/nuprl/MultiPL-E) tasks 0, 3 and 7, with 17 original input/expected-output pairs. This is a small chat-adapted sample. Wrapped or fenced code is accepted. An AndroidX JavaScriptSandbox isolate evaluates each candidate with a three-second timeout, and Java compares results outside the isolate. Unsupported sandbox devices still collect the completions, marked unscored. See the bundled notice for source and licensing.

## Decode and probes

Each of three science prompts runs once per arm with a 512-token cap and no prompt reuse. The control uses depth 2, LFU and MTP drafting. Arms 1–3 change only prefetch depth to 0, 1 and 4. Arm 4 suppresses drafting while retaining the loaded sidecar, paired kernels and MTP prefill. Arm 5 changes only eviction to LRU. Settings revert on exit. Cache contents and temperature carry over. Compare matching output fingerprints and lengths first. Different or short outputs are excluded from paired speedups. Depth controls the number of candidate loads per layer. Counters separate used prefetches, unused evictions and pending entries. Process read_bytes is sampled around decode only, with -1 for unavailable counters. It includes other process I/O. Layer-zero probes record input fingerprints and all 256 router logits for comparison across the two final-token paths on Hexagon and Vulkan.

## Host checks

Follow the native build setup in [README](README.md). Run from the repository root.

```sh
sh s26/host/test11
sh s26/host/test-trim11
"$ZIG" test s26/TensorFold/vulkan_m1/labdecode.zig
./gradlew testGithubDebugUnitTest assembleGithubDebug lintGithubDebug
python3 -B s26/tools/analyze11.py LF-Lab14-cold-profile.zip >cold14.csv 2>cold14-report.txt
```

The host simulation uses synthetic decisions and stubs for Android services, plus real disposable shell checks. It cannot verify device throughput, WebView support or model answers. The analyzer writes decision rows to CSV and task comparisons, decode metrics and layer diagnostics to the report.
