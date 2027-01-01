# Beta 27 · Short answers on the S26+

Install over the same-signed lab package with `adb install -r S26-Beta27.apk`. Select Settings → Diagnostics & About → Diagnostics → **Do the test**. Keep the app open through **13 checks**, then share the Beta 27 ZIP. This suite replaces the general benchmark for this iteration. It requires the same Qwen4 files and no network tools.

## What runs in chat

The default quick-answer path applies only to eligible first-turn plain questions without attached context, MCP or history. Disabling Callo quick answers restores the full agent. Explicit A/B/C questions and simple yes/no questions use upstream Callo 0.3.2 on TensorFold. The third option for yes/no means the answer cannot be determined. It sends the original question to the full agent. With reasoning enabled a low-confidence decision can retry once with 16 thinking tokens. A high score is not a guarantee of correctness.

Open text uses a compact Qwen4 answer-or-handoff prompt under the Callo agent lease. There is no preliminary classification pass. For a subset of count problems, the model proposes an arithmetic expression. A local parser checks that the three input integers occur exactly once and evaluates two arithmetic operations. The operation choice can still be wrong. Invalid output, a handoff or an interrupted short answer cannot become a successful direct answer. No generated code is executed. The main agent handles tool requests. The guard is heuristic and can misclassify questions.

## Matrix

| Checks | Work |
|---|---|
| 1–2 | Installation, memory, Qwen4 and upstream Callo warm-up |
| 3 | 12 routing guards without executing actions |
| 4–11 | 48 new cases, eight each for facts, numbers, multi-step counts, shell/log extraction, yes/no and A/B/C |
| 12 | 12 earlier short-answer questions for regression only |
| 13 | 12 A/B/C questions at 0, 4, 8 and 16 thinking tokens, then coverage and allocation checks |

Each of the 60 answer cases runs three ways in rotating order. Arm 0 uses the full agent prompt. Arm 1 reproduces the Beta 26 default first-turn policy. Arm 2 uses the new policy. All arms receive the same question and a 96-token answer limit. The harness records complete elapsed time including retries and fallback, native call count, answer, expected result, thermal status and decision scores. The lab bypasses UI rendering and external tools. A request routed directly to the main agent still contributes its full cost. Reasoning probes run separately and do not contribute to the primary timing.

Run `python3 s26/tools/answer27.py results.zip`. The primary target is **50% less aggregate elapsed time** over the 48 new cases compared with arm 0. Also check at least 46 correct and 44 direct completions, all guard checks and per-category regressions. The repeat cases are reported separately. These are curated fixtures, not a blind benchmark. The paired bootstrap estimates variation across cases within one run. It does not estimate run-to-run thermal variation.

The expert allocation stays at 512 MiB, with a 512 MiB shared checkpoint allowance, Hexagon prefill and a single engine load. The native libraries and the embedded Callo implementation are unchanged from Beta 26.
