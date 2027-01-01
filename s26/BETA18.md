# LocalFrontier Beta 18

Update the matching lab package with `adb install -r S26-Beta18.apk`. The build remains debug-signed. Keep the installed app and its model data in place.

**Model & Performance → Beta optimizations** starts on. Compatible Qwen4 MTP decode uses feedback-controlled prefetch at depth four, eight experts and approximate suppression of 14 attention residual updates across 11 layers. These streams had at least 99% equal values in the pooled Lab 17 sample. Skipped updates can change answers. Normalization still runs. Turn the switch off and start a fresh chat for the original decode policy. Existing user cache and NPU settings are independent.

**Capabilities & Connect → MCP servers** is always visible. Add an HTTP or HTTPS Streamable HTTP endpoint and optional bearer token. Select the saved server, choose **Enable MCP · select tool**, pick one operation and start a new regular chat. Confirm each invocation. Use **Disable MCP** to disconnect or **Remove** to delete. Android Keystore protects saved entries. Tool selection lasts for the process. Nonlocal HTTP exposes traffic including tokens to network observers. Phone tools and diagnostics can remain off.

## One pass

**Diagnostics & About → Diagnostics** starts off. Enabling it exposes **Do the test**, older reports, driver checks and local engine logging. Logs can contain private information. Disabling diagnostics stops capture and leaves saved files in place. Keep the screen open during the run. Share the profile ZIP before rerunning. Analyze with `python3 s26/tools/final18.py path/to/profile.zip`.

The suite isolates the beta setting from measurement, requests 2048 MiB of expert cache, checks Hexagon use and aborts on memory pressure. No remote MCP operations run. After warmup it compares two scoring paths on 16 labelled decisions at a fixed dispatch threshold of 14. The direct path projects from prefill. This measures classification and latency, not end-to-end direct answers.

Six prompts per workload cross six policies in balanced order. Each arm sees identical prompts and caps within an input. Articles allow 256 tokens, synthetic shell output extraction 96 and the first six bundled MultiPL-E HumanEval JavaScript tasks 192. EOS can shorten generations. Count actual token intervals per decode second. JavaScript grading uses an isolated sandbox when available. Missing sandbox results are unscored. Compare task outcomes separately from output hashes and route changes. The small sample is exploratory.

| Arm | Policy |
|---|---|
|19|Eight experts with feedback prefetch|
|14|Control plus the beta stream mask|
|15|Top six experts|
|16|Top four experts|
|17|Replace uncached ranks seven and eight with unused resident experts within 0.5 logit when available|
|18|Retain four to eight experts to reach 85% of the routed weight|

Arms 15–18 retain all streams. Changed expert weights are renormalized separately from the shared expert. The lab instruments both MTP lanes, including rejected drafts. Hashing and counters add overhead relative to everyday chat. A single changed value does not invalidate a trial. Check task correctness, runtime, thermal state and memory together.
