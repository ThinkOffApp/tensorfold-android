# Lab 10 on the S26+

## Run once

Install the matching lab build over Lab 9 with `adb install -r S26-Lab10.apk`. The package is com.thinkoff.tensorfold.lab, version code 22. Keep the existing application data. Rebuilding with a different signing key prevents an in-place update.

Choose **Settings → Room · decision benchmark** for the primary pass. Keep the phone in the foreground, unplugged if possible, under similar conditions to Lab 9. Allow roughly 15–25 minutes, depending on memory availability, packing and thermal pauses. Use **Share ZIP** to send LF-Lab10-room-profile.zip, even if a check fails. Cold runs use the same schedule and their own file. Stay within the manufacturer's operating limits. Repeating the same condition replaces its file.

## What constitutes progress

This is a fixed application benchmark. Wall time starts just before the engine call and ends after the result and expert trace are copied. It includes JNI setup, dispatch, scoring and chat state restoration. Time spent checking Android memory, filesystem logging, cold initialization, warmup and network tools is outside this interval. Report p50 and nearest-rank p95 separately for each workload. The phone uses nearest ranks for both. The Python report uses the midpoint median and the stricter stable-thermal filter for descriptive tables.

* **Primary endpoint** is mean paired change in wall milliseconds on the eight Lab 9 sentiment inputs at 2048 MiB, with the existing per-token frequency policy. Only the first room run is confirmatory. Use the complete set of eight fresh control-policy blocks. Each contributes one mean of eight guarded-minus-baseline differences. The two-sided randomization test enumerates all 256 block order flips. Require a negative change, p below 0.05, all eight blocks and every primary pair passing score and activation checks. Include thermal transitions in this primary calculation to avoid selectively dropping slow observations. The report also shows stable, same-status descriptive comparisons. Missing primary blocks give an inconclusive result. A rerun after reviewing outcomes is a replication.
* Each of eight pairs of fresh engine blocks uses a seeded shuffle of the inputs, randomized cache-policy order and separate randomized arm flips. Each workload uses a warmup followed by two rounds of eight different inputs. Each prompt sees both arms in the same position in opposite rounds. The starting arm alternates within a round. This estimates the result of the scheduled execution, including cache carryover. The units of randomization are blocks. A single phone and a fixed prompt set limit generalization.
* **Secondary analysis** compares process read bytes per decision across the eight paired blocks. Both policies retain 98% of historical frequency on layer wrap. The experimental policy counts each distinct expert once per prefill chunk instead of once per token using it. The model still evaluates every routed token. Decode and ordinary chat are unchanged. The read test is exploratory and unavailable when the kernel counters are missing. Check latency and accuracy before adopting a policy.
* **Routing workload** uses the same Qwen4 weights and a separate 75-token prefix for eight labelled choices between answering directly, handing off to the main model and using a live tool. This tests the decision only. Actual MCP calls run separately, including three timed model-driven, authenticated loopback time lookups. The first includes initialization. Any selected remote MCP server gets discovery only.
* **Guarded scoring** uses fewer synchronization points and resident-first confirmed expert loading, with direct prefill scoring through 18 new tokens on these fixtures. Longer inputs keep the separate final step. Lab 9's 0.01 absolute score and option mass limits, top token, minimum mass 0.10, expected label and chat continuation checks remain. Timing tags distinguish measured calls, warmups and probes.

## Numerical diagnosis

After the first two successful blocks, run the 38-token input through separate and direct scoring with Hexagon-assisted prefill, then separate and direct scoring with Vulkan prefill. Each of the eight diagnostic requests records 40 main layers × two final token lanes (80 records, excluding the MTP sidecar) after existing synchronization points. Each record contains hidden-state, router-input, router-logit and ordered-pick fingerprints, the selected versus unselected router margin, expert 97's logit and the lowest selected logit. No full activation vectors are exported. Probes are excluded from timings. The analyzer compares the earliest observed differences per stage. Fingerprints establish where values differ at sampled boundaries, not which instruction caused the difference.

The original version 22 build required 82 records in error. It could repeat the first variant after every validated block. Such a report can still establish the timed endpoint, but cannot establish the first differing layer across the four variants. Check the diagnostic group count separately.

The synthetic precision test varies partial-sum rounding every 512 terms in a toy projection. Its 49,152 samples gave 688 changed top-eight sets among 14,595 tied or close margins and eight among 34,557 wider margins. These counts test sensitivity only. The replay uses recorded demand groups, simulated cache placements and one credit per distinct demand. It omits true token multiplicities, chat loads and speculative prefetch. With two rounds of changing Lab 9 inputs, retaining 85% instead of 98% increased simulated mean misses at 2 GiB from 539 to 593. Increasing the simulated 98% cache to 2304 MiB lowered them to 471. Neither simulation estimates on-phone latency.

## Memory policy

The test selects 2048 MiB when free memory covers the allocation plus at least 2200 MiB. It can step down to 1536 or 1024 MiB or skip the block. The two final exploratory 2304 MiB blocks require an additional 768 MiB of reserve. Automatic chat allocation on an SM8850 with under 13,500 MiB RAM is capped at 2048 MiB. User-selected overrides remain intact.

The lab checks available RAM before and after each engine request and observes Android trim signals. Low-memory status or available RAM at or below the larger of 896 MiB and the Android threshold plus 384 MiB triggers release. The native engine owns fixed Vulkan buffers. Resetting it behind the engine lock discards the resident experts, KV cache and warm prefix, leaving on-disk weights and saved conversations alone. The current block is interrupted and the next block capped lower. Pressure at the minimum stops the run. Ordinary chat responds to critical trim signals by queuing a reset behind active generation and lowering the process-local automatic budget. Android may still terminate the process before a request completes.

A planned drill after the 16 core blocks logs process PSS before and after release and tests a fresh 1024 MiB engine with a two-turn chat, if memory permits. The PSS change covers the whole engine and can lag driver reclamation. No deliberate exhaustion of device memory is required.

## Reproduce

Run from the repository root. The analyzer writes CSV on stdout and the report on stderr.

```sh
python3 s26/tools/analyze10.py LF-Lab10-room-profile.zip > room10.csv
python3 s26/tools/test10.py
# Optional NumPy simulations
OPENBLAS_NUM_THREADS=1 python3 s26/tools/precision10.py
python3 s26/tools/replay10.py LF-Lab9-room-profile.zip --shuffle
```

The tokenizer host check uses the environment from [the build instructions](README.md) plus QWEN_META pointing to the Qwen4 tokenizer directory. Run `sh s26/host/run10`. The checked-in fixture covers all 16 inputs in both arms at three thermal states, plus four probe configurations. Requests10.java regenerates the fixtures and the schedule from the compiled application classes. Use analyze.py for Lab 9 and analyze8.py for Lab 8.
