## LocalFrontier S26+ Beta 30

[Download the signed APK](https://raw.githubusercontent.com/brianreborn/tensorfold-android/downloads-beta30/S26-Beta30.apk) · [ZIP download](https://github.com/brianreborn/tensorfold-android/archive/refs/heads/downloads-beta30.zip) · [SHA256SUMS](https://github.com/brianreborn/tensorfold-android/blob/downloads-beta30/SHA256SUMS)

Install S26-Beta30.apk over Beta 29 using Android or `adb install -r S26-Beta30.apk`. The ZIP contains the same APK. This signed debug build uses the separate lab package and existing Qwen4 model files. Weights are not bundled. The Hexagon and Vulkan libraries are unchanged.

### Live changes

- Callo retries patch selections below 80% confidence, subject to the existing acceptance checks and context limit. Arithmetic retains 90%. Both use up to eight thinking tokens on retry.
- Read selected Git branch, compiler error line, Python exception type, npm error code, package version, file size and process ID fields locally. Paste the output followed by a separate line such as “Return only the compiler error line.” After a confirmed MCP call, a matching request can also use the reader. Ambiguous fields defer to the agent.
- Recognize additional count and discount wordings. Compact JavaScript generation requests plain function definitions.

### Phone test

Select Diagnostics → Do the test and share the Beta 30 ZIP. Keep the app open through 17 checks. The earlier 312 trials are joined by 20 additional repair trials. The full agent and 75%, 80%, 85% and 90% retry thresholds each tackle the same four new bugs. Each session rewrites a temporary script with fixed candidates, runs it and retrieves both reports through authenticated loopback MCP. No generated shell commands or user endpoints are used. The session is a sequence of independent repairs with a shared file and warm engine. It does not measure external network latency or a persistent conversation.

HumanEval logs the original grade separately from the grade after removing an enclosing pair of single backticks around a function. Timing includes any extra evaluation. Run `python3 s26/tools/work28.py RESULTS.zip` from the source checkout to audit the report, including the separate MCP timings. This release has passed host tests. S26+ performance remains to be measured.
