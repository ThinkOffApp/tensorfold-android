# Beta 28 — S26+ coding workload

Install over Beta 27 with `adb install -r S26-Beta28.apk`. Enable Diagnostics under Settings → Diagnostics & About, select **Do the test**, keep the app open through all 16 checks and share the Beta 28 results ZIP. The new policies run only in diagnostics. The existing chat and MCP behavior remains in place.

## Primary workload

Every arm gets 12 shell repairs (six bugs each with normal output and shell tracing) and eight MultiPL-E HumanEval JS tasks. Order rotates within each task. The reported combined time is the sum of these 20 workflow times per arm. A task remains in the total even if it fails. No timing estimate extrapolates to a different mix of coding work.

| Arm | Shell | JavaScript |
|---|---|---|
| 0 | Full agent prompt sees raw output at each step | Full agent prompt |
| 1 | Remove trace lines, use upstream Callo for each decision | Same agent prompt with function-end stop |
| 2 | Parse first failure and summary, use Callo for patch | Compact coding prompt with function-end stop |

Each repair runs a fixed shell program with three assertions, identifies the first failing case, chooses among three fixed expressions, reruns the program and grades the verdict. Invalid selections rerun the original. Only predefined programs reach the shell. The patch step sees the original output independently of the first answer. A pass requires a correct diagnosis, passing tests and correct verdict. The separate fixed count measures the repair alone. Callo may retry once with eight thinking tokens and fall back to the full agent. Main replies have a 96-token ceiling. Verbose repeats are correlated with plain runs. Comparing arm 1 with arm 2 isolates parsing on shell tasks. The agent comparison includes trace filtering.

HumanEval uses a 192-token ceiling for every arm and executes generated functions in Android's JavaScript sandbox against the bundled inputs. Missing sandbox support invalidates the run. Timing includes per-task grading, shell launches, retries and fallback. Suite initialization, sandbox startup, thermal waits between tasks, UI and external MCP traffic are excluded. This is a controlled local benchmark of output reading, constrained repair and generation. It does not measure autonomous repository edits or network latency.

## Secondary checks

OPS28 compares numeric answers, corrected expression prompts and Callo operation selection for eight count problems. QUICK27 and BUDGET27 retain the prior short-answer and reasoning controls. These are separate from coding totals. The same Qwen4 files, Hexagon, 512 MiB expert cache and 512 MiB shared checkpoint limit apply throughout.

Run `python3 s26/tools/work28.py RESULTS.zip` for the paired audit. Inspect per-stage timing, fixes, full passes, matched successful pairs and total seconds per success together. Do not infer a speed win from faster failures.
