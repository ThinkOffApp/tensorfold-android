# Qwen4 release validation

[Release tracker #6](https://github.com/brianreborn/tensorfold-android/issues/6) owns the schedule and links to each test matrix. Keep the three milestones. Start with shared model storage and finish with KV archive restore. **Judge a coding repair by the final tested change.** An extra edit, tool call or retry carries no correctness penalty. Measure performance separately.

Follow the [parallel device plan](device-test-plan.md) for S26+, A57 and Note9 assignments. The [A57 checks](a57-validation.md) cover the shared app UI, scripted project tools and smaller engines. Keep them separate from S26+ Qwen4 Connect readiness, autonomous tool replay and graded Hermes repairs.

## Current handoff

See the [updated issue order](https://github.com/brianreborn/tensorfold-android/issues/6#issuecomment-8189639825). Android and the engine’s Android release branch move together in [#38](https://github.com/brianreborn/tensorfold-android/issues/38). Check [mapped file ownership](https://github.com/brianreborn/tensorfold-android/issues/35) before switching to [the new NVFP4 variants](../README.md#switch-qwen4-checkpoints).

1. Run the unit and host checks first. Use disposable files for interrupted downloads, active and pending maps, and cleanup. Verify a third or fourth installation protects shared objects.
2. Verify the saved Coder window survives saving settings on a dense model and switching back. Compare the device preview with Connect model metadata. Repeat the 3,308-token failure with a long tool result. Confirm that a Chat-only server override leaves Coder unchanged.
3. For [#37](https://github.com/brianreborn/tensorfold-android/issues/37), compare identical assistant and tool histories under all three display settings. Check that every retained trace is present once in the structured message and absent from visible answer text. Verify reload, export, follow-up with effort Off, and whole-turn compaction. Check client-supplied history separately.
4. Record the selected model ID and revision, time to first output, first answer and any tensor error for each new checkpoint. Return to the old model afterward. Never infer a successful load from the file inventory.

| Sprint | Implementation order | What to establish before moving on |
| --- | --- | --- |
| 1 | [#7](https://github.com/brianreborn/tensorfold-android/issues/7) ownership → [#8](https://github.com/brianreborn/tensorfold-android/issues/8) recovery → [#7](https://github.com/brianreborn/tensorfold-android/issues/7) cleanup UI. Start [#9](https://github.com/brianreborn/tensorfold-android/issues/9) measurements and [#10](https://github.com/brianreborn/tensorfold-android/issues/10) fixtures alongside this work. | Exact survivor inventory on disposable data, safe restart, verified grader and six recorded baseline outcomes |
| 2 | [#14](https://github.com/brianreborn/tensorfold-android/issues/14) startup → [#11](https://github.com/brianreborn/tensorfold-android/issues/11) tool replay → [#13](https://github.com/brianreborn/tensorfold-android/issues/13) token accounting → [#3](https://github.com/brianreborn/tensorfold-android/issues/3) reasoning recovery. Repeat [#11](https://github.com/brianreborn/tensorfold-android/issues/11) and [#13](https://github.com/brianreborn/tensorfold-android/issues/13) with recovery enabled. | A usable endpoint, attributable tool calls, bounded decoding and intact turns under context pressure |
| 3 | #12 sustained repairs → #15 performance analysis → serialized ownership checks → #16 archive replay | Graded repairs, matched measurements, isolated clients and verified continuation |

## Connect startup check

On the development branch, opening the app with Server mode enabled or enabling it in Settings starts GPU validation for an installed model without a saved verdict. Wait for Ready. A changed runtime may return HTTP 503 during validation. A saved failure still requires review in the app. Stopping the check or closing the activity leaves an unfinished check eligible for retry.

Record the first authenticated completion after launch before sending a local prompt. Compare a Java-only update with a changed engine, and verify that interrupted validation leaves no false pass, failure or crash marker. Check that an empty HTTP request receives 400 and a subsequent valid request still works.

Run the same suite with `--mode tools` to request two streamed calls and return fresh values in reverse call order. It verifies the IDs and the final answer, records an attempt and removes its temporary adb forward. Neither lookup executes generated code.

## Hermes wired-harness setup

For an interactive session, start with the [Hermes example](../connect/examples/hermes/README.md). The automated suite below creates its own temporary profile.

The coding comparison uses the actual Hermes `AIAgent` loop with TensorFold Connect on the phone. It does not run model-generated Python: Hermes receives three test tools (`read_sources`, `patch_source`, and `test_sources`), and the test tool grades the edited files in a temporary directory. The fixtures cover storage ownership, streaming-frame handling, and migration formatting. The separate smoke arm calls Connect directly and is not counted as an agentic coding pass.

Set up a Hermes source checkout with its documented Python dependencies. Point `PYTHONPATH` at the checkout containing `run_agent.py` and the `tools` package. In the app, select Qwen4, enable Connect, and leave the app reachable over ADB. `scripts/qwen_qa/suite.py` reads the app's Connect key over `run-as`, creates a temporary ADB forward to port 8765, and removes that forward when it exits. Each repair attempt gets a temporary `HOME` and `HERMES_HOME` with tool discovery disabled; the selected tools are registered by the test itself. No persistent Hermes config or user credentials are written by the suite.

Example for one isolated repair (replace the serial and Hermes checkout path):

```sh
export PYTHONPATH="/path/to/hermes-agent${PYTHONPATH:+:$PYTHONPATH}"
python3 scripts/qwen_qa/suite.py 192.168.4.20:45321 \
  --output build/qwen4-validation/hermes-storage-high \
  --revision HEAD --mode repairs --task storage --effort high
```

Use `--effort xhigh` for the paired effort, omit `--task` to run all three repair fixtures, and use `--mode smoke` for the direct Connect baseline. The suite records model, app and engine revisions, APK/native-library hashes, thermal state, latency, tool events, grade, and output under the requested directory. Inspect `attempts.jsonl` and each run's log; a timeout, dependency failure, or missing grade is an incomplete attempt, not a failed code repair.

**Recorded setup result:** the direct Connect smoke returned the requested `ORANGE` on `qwen4-listed` (1.697 s to first token, thermal state 1). The Hermes repair attempt did not reach a model turn: Hermes import failed because the checkout's Python environment lacked `requests` (`tools.environments.managed_modal`). The repair harness and fixtures are present, but a graded Hermes coding pass remains unverified until Hermes dependencies are installed in the test environment and the suite records a completed grade.

## Sprint 1 · Protect data and establish the baseline

### 1. Prove what cleanup is allowed to remove (#7)

Start with a disposable two-variant store. Build expected paths, hashes, lengths and owners directly from the fixture bytes. Deriving expectations from `ModelStore.target()` would repeat a resolver error in the test. Include installed and pending maps, a legacy file, a manual path and unrelated sentinels. Use identical filenames with different content and identical content under different names.

Exercise the production preview and deletion paths from fresh copies in both directions. The #7 fixture expects 113 orphan bytes, 103 or 107 variant-exclusive bytes, and zero on a repeat. Verify retained hashes and resolvable paths independently. Recheck ownership between preview and confirmation. If a reservation arrives, the confirmed selection may shrink but must never grow.

**Checkpoint at 6119045.** Three fixes need integrated coverage. Commit 39256ad limits variant cleanup targets, 68af2be retains the installed map and pending reservation on an incomplete update, and 6119045 guards downloader replacement. The recorded 154 JVM tests, four migration helper tests and APK launch cover only part of this work. The next test is the two-variant inventory through the actual cleanup entry points. Keep the phone's installed weights read-only.

### 2. Interrupt real state transitions (#8), then finish the cleanup UI (#7)

Reuse the same survivor checks at every restart. Exercise reservation, partial transfer, verification, object publication, map replacement, pending marker removal and migration by rename or copy. Start a fresh fixture process after each injected interruption. Sweep orphans before resuming. After an interrupted update, the old or new complete revision must remain recoverable. An interrupted first install must be resumable or safely restartable. A pending object can be the only copy of completed work even when the installed map has no reference to it.

Test wrong offsets and totals on HTTP 206, a server ignoring Range, 416, truncated data, checksum failure, failed replacement, cancellation and low space. Check that no unverified bytes are published. Run the ADB migration helper against redirected roots separately. It exercises a different path from in-app migration.

Once the filesystem results are known, repeat representative interruptions with Android instrumentation in an isolated root. Drive Download, Retry, Resume, Cleanup and cancellation through accessibility. Compare displayed logical bytes with the observed inventory, including copy fallback, partials and packed experts. Track allocated blocks and free space separately. This order distinguishes ownership errors from display errors. An APK launch alone cannot establish either result.

### 3. Prepare the comparison and coding tasks in parallel (#9, #10)

Freeze the control revisions and record the harness before collecting results. Start the runner and offline grader while storage work proceeds. A safety fix can proceed immediately. Reproduce its failing case on a disposable checkout of the relevant parent and replay on the fix. Never reinstall a vulnerable control over a user's live model store to recreate a failure.

- Validate the run records with synthetic failures, then run the same build twice (A/A) to estimate noise and one matched A/B smoke pair to check attribution. Keep each APK, engine, loaded library, model and harness identity with its result.
- For each repository below, prove that a known broken tree fails and a reference repair passes independent hidden tests. Freeze the prompt, tool feedback, grader, allowed files and test limits. A grader that accepts the broken tree invalidates every apparent model pass.
- On the S26+, verify an authenticated completion and a fresh tool-result nonce before the clamp smoke test. A successful model listing can precede GPU validation. Record any required first-run check separately. Keep phone measurements serial so installation, storage I/O and other runs do not compete with inference.
- Run each repository once at High and once at XHigh on the same reference build and variant. Record all six outcomes, including timeouts and infrastructure failures. These establish the starting point before changes to inference. Keep failed model attempts in the baseline. An unavailable device or invalid grader leaves that case unmeasured.

## Sprint 2 · Establish the failure source before changing decoding

1. **Startup (#14).** Capture the existing behavior on a Java-only upgrade, cold process and warm request. Check a real completion after each. Verify that compatible updates can reuse validation and that native, driver or unknown compatibility changes still trigger safe checks. A readiness 503 can otherwise consume a harness retry before the model sees any input.
2. **Tool delivery (#11).** Replay scripted calls through local MCP and Connect with a disposable provider. Verify owner, permissions, typed arguments, one matched result, actionable errors and cancellation in JSON and SSE. Record callback pieces and native accepted tokens separately. A replay makes a lost result reproducible without relying on the model to choose the same call twice.
3. **Context accounting (#13).** Use the #11 ledger and the fixed #10 repositories to force compaction. For 16K, 32K and 64K, test one rendered token below, at and above the effective input ceiling. Include the 48K picker case, reply overrides, a large tool catalog and an oversized latest turn. Check system text, latest request, complete call/result pairs and correction ownership. Measure prefill counts before attributing an incomplete answer to reasoning.
4. **Thinking recovery (#3).** Save a reproducible pre-fix trace early. Once token accounting is reliable, test repetition and non-repeating exhaustion, natural and forced close, explicit Off recovery, MTP on/off, valid long code and user cancellation. Verify the boundary advances native state, retries share the original budget and thought text cannot trigger tools.
5. **Recheck the interactions.** Place a correction or one permitted recovery at the context boundary and replay #11 and #13. Verify no duplicated effects, lost latest turn, bypassed quota or retry after cancellation. Run the fixed High/XHigh cases on the integrated build. Sprint 3 adds sustained follow-ups to these same fixtures.

Host tests can proceed in parallel. The sequence above governs live diagnosis and integration. A startup problem should block only runs that actually need that endpoint.

## Sprint 3 · Verify repairs before attributing performance

1. **Sustained sessions (#12).** Keep the tree and conversation across an initial repair, a follow-up requirement and a final test request. Reset between attempts. Repeat on Hermes and the installed chat, reporting each route and variant separately. Regrade the final diff even if an earlier patch passed. Verify the agent's report against the tool ledger. An expired watchdog leaves the repair unverified.
2. **Performance attribution (#15).** Compare controlled runs once the grader and behavior are stable. Freeze the serial, feedback-off configuration before adding optional runtime behavior. Explicit effort selects the main path in `AgentRpc.policy()`. Test Callo with a separate eligible request and verify which route ran. Recheck any claim affected by later runtime changes.
3. **Runtime isolation.** Keep existing thermal safety controls active. Verify that queued clients cannot cancel one another or access each other’s state.
4. **After release.** Keep advanced concurrent inference (#2), opt-in thermal feedback (#4) and skills outside this candidate.
5. **Archive integrity (#16), last.** Compare deterministic restored continuation against cold replay after process death and chat switches. Prove a real restore hit, then test model, precision, prefix and format mismatches, truncation and interrupted reads. Verify safe fallback and no foreign state on the following request.

## Coding workload

The clamp exercise is a smoke test. Use High and XHigh on the following fixed, disposable repositories with the same prompt, tool definitions, time allowance and hidden tests for each build.

1. Repair a shared storage manager spanning manifests, cleanup and resume logic. Grade by filesystem snapshots after interrupted updates and deletion in both directions.
2. Repair a streaming client and its retry state machine. Replay split UTF-8, interleaved tool fragments, malformed frames and disconnects. Require exactly one invocation per valid call.
3. Implement a persistence format migration across a parser, CLI and tests. Require backwards compatibility, idempotence and recovery from partial writes.

Require reading files, producing a patch, running tests and reporting the result. Grade independently in a sandbox without network or credentials. Record retries and elapsed time for diagnosis. Keep the original six cases available for comparison across all three sprints.

## Performance comparison

Use Android `4e53676` and engine `79b4e528e` as the pre-sprint reference. For earlier optimizations compare the specific change with its parent or toggle it off in an otherwise identical build. Verify loaded native library and weight hashes. Report incompatible pairs as unmeasured. If the grader, tool feedback or prompts change, rerun both arms with the new harness.

Hold device, model, sampling, effort, context, backend, expert settings, power state and starting thermal range constant except for the factor under test. Separate cold process, warm engine and prefix reuse. Match input token IDs and decode length for engine comparisons. For coding sessions match starting conditions and allow later actions to differ. Alternate AB and BA across at least five matched pairs per reported condition. Retain raw results including failures.

Report paired median and range for time to first token, prefill and decode rates, peak PSS, prefix reuse and time to verified solution. Include temperature and thermal state before and after, all attempts in the success rate and failed attempts in total time per solved task. Expand the sample when changes are comparable to ordinary variation. Claim a speedup only for repeatable gains without a quality regression.

## When to repeat tests

For each fix, reproduce the failure on the relevant parent, keep a regression test and rerun the affected cases on the candidate. At integration, run the complete host suite and affected device flows. At each sprint boundary, record the common coding results, unresolved failures and evidence links in #6. Reserve full paired repetitions for comparisons that support a performance claim.

Stop the affected run on unexpected file changes, unintended execution, cross-session data, a crash, reboot or thermal stop. Preserve the evidence and continue independent tests. Distinguish blocked, failed and passed results. A later successful retry does not erase the original failure.
