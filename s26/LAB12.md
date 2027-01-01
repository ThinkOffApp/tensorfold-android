# Lab 12 on the S26+

Use `adb install -r S26-Lab12.apk` over the same-signed Lab 11.1 installation (package com.thinkoff.tensorfold.lab, new version code 25). Keep the existing Qwen4 weights. Choose **Settings → Room · Lab 12 test**, leave it in the foreground, then **Share ZIP** even if a check fails. Cold uses a separate file and the same settings.

The 17 phases retain the [Lab 11.1 startup checks](LAB11.md) and a fixed 2 GiB expert cache until the final recovery drill. Real pressure during the benchmark still stops the pass and resets the engine so data from different cache sizes stays separate.

## What to check

* **Prefix hits** should reach 4/4. One detached decision checkpoint (about 63 MiB on the previous phone run) survives normal generation until reset or model change. Three live routes and a replay must reuse 87 matching tokens. The replay must reproduce the original scores after chat and authenticated loopback MCP.
* **Recovery** releases 819 MiB of expert capacity and checks continuation and decision scores without reloading. In normal chat a pressure callback now tries this once on compatible engines and checks memory again after 300 ms. Persistent pressure, another pressure event or an unsupported trim can trigger a full reset. The drill alone cannot verify Android callback delivery.
* **Hexagon** should report 24 probes. The paired path now records a single active lane at positions 89 and 91 and two at 94. Inspect numerical differences separately from coverage. Arithmetic checks accept a correct final number after working and record bare-answer compliance separately.
* **Routing** tests the compact prompt on 72 rotated examples and three live requests. A fallback or winning score below 0.75 triggers the full question with the same rotation. Its temporary checkpoint adds memory during verification and preserves the compact checkpoint. Compare initial and final correctness alongside the combined inference time. This policy is experimental and confined to the lab.
* **Storage** runs four prompts across five modes twice in opposite order. Mode 0 is the control, 1 reads into mapped Vulkan buffers with scratch fallback, 2 sorts pending reads, 4 caps workers by thermal status and 7 combines all three changes. All 40 rows must match control scores. Check vectored reads and retries before attributing speed changes to direct reads. These modes apply only to the storage trial. Two repetitions are exploratory.

## Analyze and reproduce

From the repository root run the following with the exported ZIP. The analyzer also reads Lab 11 reports.

```sh
python3 -B s26/tools/analyze11.py LF-Lab12-room-profile.zip >room12.csv
```

With the native build environment from [README](README.md), run the simulated pass, trim checks and packed read test on a Linux host.

```sh
sh s26/host/test11
sh s26/host/test-trim11
cc -Wall -Werror -Is26/TensorFold/vulkan_m1 s26/host/read12.c -o /tmp/lf-read12
/tmp/lf-read12
```

Host checks cover simulated reports, mocked memory release, offsets beyond 4 GiB and incomplete reads. Device measurements are still needed for driver behavior, memory recovery and latency.
