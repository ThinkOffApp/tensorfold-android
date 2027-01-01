# HumanEval benchmark protocol

Use HumanEval to measure one-shot function generation. A request contains one task; the model gets no tools, test feedback, retries, or correction turns. The original HumanEval evaluator runs the supplied tests after generation. Multiple samples for pass@k are independent attempts, not an agent repair loop. Evaluate tool use and iterative repairs separately with an agent benchmark.

For each run, record the exact dataset and evaluator revisions, model weights and revision, device, installed APK and native library hashes, prompt and output extraction, reasoning effort, sampling parameters (including when unset), output budget, timeouts, and all outcomes. Identify the prompt protocol: the original completion-style prompt and a chat instruction requesting a full program are different configurations. Run all 164 tasks and preserve failed and incomplete attempts. Do not compare scores without checking these settings.

Use the official `openai/human-eval` evaluator, in an isolated container with network disabled and resource limits. Pin the evaluator commit. Count one independent response per task as pass@1; estimate pass@k only with at least k samples for every task. If answers are complete programs, record the conversion to the evaluator's completion format; do not silently substitute a different scoring rule. Output-format repairs or different prompts are separate, clearly labeled variants.

For Qwen4 comparisons with Angel's current Hermes configuration, explicitly request **Low** reasoning and record it; test Off, High, or XHigh as separate variants. Set and record a reply budget large enough for the reasoning and answer, and report exhaustion rather than silently retrying. This establishes a reproducible comparison with that Hermes setting; it does not imply that one effort level is universally standard or that a one-shot HumanEval run measures Hermes's agent performance.

Keep raw prompts, generated answers and grading logs in a private run directory. Publish a sanitized per-case outcome ledger, summary, complete provenance and limitations. Keep the original score when regrading or changing the protocol.

The [S26+ report](s26-humaneval-2026-12-30.md) describes the existing Off run. Its [official evaluator regrade](s26-humaneval-2026-12-30-official-regrade.md) preserves its full-program chat prompt and should not be confused with a new completion-style generation.

To repeat that regrade, check out `openai/human-eval` at `b9453e8f1865df0a0057a1383767caa400acfbcf`, and run `bash scripts/benchmarks/official-regrade.sh DATASET RUN_DIR EVALUATOR_CHECKOUT` from a benchmark screen. The grader host defaults to `miryam`; `HUMANEVAL_GRADER_HOST` and `HUMANEVAL_GRADER_IMAGE` select another host and prebuilt image. The image must contain Python 3.12, NumPy and tqdm; the recorded run also installed fire and termcolor. Build it ahead of time, record its immutable image ID, and keep the printed local and remote temporary directories private. The wrapper validates the evaluator revision and dataset hash, uses the original evaluator in a restricted rootless container, and saves its raw results privately.

## S26+ one-shot diagnostics (#55)

Use the December 30 High and Off ledgers to select cases that failed either run or took over ten minutes on High. Keep these results separate from full-suite scores. The pilot has 20 cases under 90 seconds on High. The reserve has 31 cases and the slow group has eight. Keep order, weights, effort, engine, device settings and starting temperature comparable.

Install the fence-wait control built at fac15e1 with an in-place update. Restart the app and verify the server advertises High. Run from the repository root with the installed APK path and the S26+ serial.

```sh
ANDROID_SERIAL="$serial" S26_APK="$apk" S26_SUBSET=pilot S26_PROMPT_PROFILE=control \
  bash scripts/benchmarks/s26-coder-default-humaneval.sh
```

Compare diagnostic.json against the earlier High pilot (7/20, 8.848 median completion tokens per elapsed second). Investigate a drop over 10%, thermal refusals, new failures or unusually long requests before continuing. Repeat with the original build under matched conditions if the result is ambiguous. Effective throughput includes request overhead and any thermal waits.

After the wait change clears that check, use separate run directories on the candidate APK. Compare these profiles on identical cases.

- `control` sends the task alone and opts out of the server default.
- `coder` adds the tool-free Coder instructions.
- `review` adds the generic self-check to Coder.
- `server` leaves prompt selection to the installed server. Record its build and advertised defaults.

No profile supplies tools, tests, solutions or grader feedback. Resume the same trial with S26_RUN_DIR. A grader retry reuses the saved generation. An incomplete group cannot yield a diagnostic score. Use S26_SUBSET=reserve and then S26_SUBSET=slow for follow-up. Keep raw run directories private.
