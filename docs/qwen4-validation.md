# Qwen4 release validation

Run the coding and performance suite throughout the three sprints. Keep each fix independently reversible. Record failures, device disconnects and incomplete runs. Never use production weights as disposable cleanup fixtures. The current schedule is tracked in [issue 6](https://github.com/brianreborn/tensorfold-android/issues/6).

## 1. Shared model storage and baseline

- Exercise both directions of stock and added variant removal with synthetic files. Include same name with different hashes, identical objects under different names, external paths, paused downloads, damaged maps and a stale manifest.
- Interrupt download, migration and map replacement at each durable step. Restart, resume, and repeat cleanup. Compare predicted and actual file bytes, independently hash retained files and check that a second cleanup frees nothing.
- Verify real installs read-only before and after a disposable test. Establish the performance baseline described below.

Exit when no retained or manually managed file changes and the estimates agree with the fixture inventory.

## 2. Agent reliability, context and startup

- Address [runaway thinking](https://github.com/brianreborn/tensorfold-android/issues/3). Test repetition, valid long reasoning, a forced end of thought, cancellation and recovery. Check that retries share the original budget, preserve tool results and never execute text inside thoughts.
- Run the coding suite through Hermes and the installed app. Check streaming, malformed arguments, explicit tool errors, denial and retries.

- Sweep 16K, 32K and 64K. Use actual token counts immediately below and above each limit. Preserve the system instruction, latest request and matched tool results. Reject an oversized latest turn.
- Measure first request after install, process restart and a warm turn. Keep GPU validation for engine or driver changes. Test Java-only upgrades separately.

Exit when runs terminate within budget, failed tools give actionable feedback, context boundaries hold and startup checks behave correctly.

## 3. Coding, performance and runtime resilience

- Run sustained High and XHigh coding sessions and independently grade the final repairs. Correctness is the acceptance criterion. Additional iterations or tool calls do not make a correct repair fail.
- Repeat under sustained load and report throttling. Identify which changes produce a measurable benefit before retaining performance claims.

- Test opt-in [thermal feedback](https://github.com/brianreborn/tensorfold-android/issues/4) with simulated transitions and bounded notifications.
- Evaluate [concurrency](https://github.com/brianreborn/tensorfold-android/issues/2) with isolated sessions, cancellation and memory measurements before attempting shared scheduling.
- Last, verify KV archive restore after process death and chat switches. Reject truncated snapshots and mismatched model, precision or format. Compare continuation with clean replay.

## Coding workload

The clamp exercise is a smoke test. Use High and XHigh on the following fixed, disposable repositories with the same prompt, tool definitions, time allowance and hidden tests for each build.

1. Repair a shared storage manager spanning manifests, cleanup and resume logic. Grade by filesystem snapshots after interrupted updates and deletion in both directions.
2. Repair a streaming client and its retry state machine. Replay split UTF-8, interleaved tool fragments, malformed frames and disconnects. Require exactly one invocation per valid call.
3. Implement a persistence format migration across a parser, CLI and tests. Require backwards compatibility, idempotence and recovery from partial writes.

Require reading files, producing a patch, running tests and reporting the result. Grade independently in a sandbox without network or credentials. Track first-attempt passes, success within budget, retries, timeouts, invalid calls and unrelated edits.

## Performance comparison

Freeze the harness separately from the builds. Start with Android 4e53676 and engine 79b4e528e as the pre-sprint reference. For earlier optimizations, compare the specific change with its parent or toggle it off in an otherwise identical build. Verify the loaded native library and weight hashes. Report incompatible pairs as unmeasured.

Use the same S26+, model, sampling, effort, prompt token IDs, context, backend, expert settings, power state and starting thermal range. Separate cold process, warm engine and prefix reuse. Alternate AB and BA order across at least five paired runs per condition. Use a fixed decode workload to isolate throughput from answer length. Retain raw timings, output counts and failures.

Report median and range for paired changes in time to first token, prefill and decode tokens/s, peak PSS, prefix reuse and time to a verified solution. Record temperature and thermal status before and after. Include failures in success rates and total time per solved task. Expand the sample if changes are comparable to run-to-run variation. Claim a speedup only for repeatable gains without a quality regression.
