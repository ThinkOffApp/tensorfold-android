# S26+ HumanEval, 2026-12-30

One sample per task, graded against the HumanEval tests: **137/164 passed (83.54%)**; 27 failed, 0 empty. This is a single-sample result, not a repeated-sampling estimate or a coding-agent benchmark.

- Model alias: `qwen4-coder`; reasoning effort: `default (advertised: high)`; maximum output: `server default (advertised: 16384)` tokens.
- Device: Galaxy S26+; installed Android GitHub lab build. The exact source commit of the installed APK was not independently recorded.
- Dataset SHA-256: `b796127e635a67f93fb35c04f4cb03cf06f38c8072ee7cee8833d7bee06979ef`.
- APK SHA-256: `0183ea6f32840ddff5b1ded47470ee39641cfc248de9307fd0e061ba02e143e4`.
- Installed packaged native library SHA-256: `794f4ee9f003799191315bc155ac3d661d851a2336ebdc02b0e809280a267446`.
- Pre-packaging source native library SHA-256: `8ce9669c84eb8bf75d431c26ac103730abae581ebbad7a2ac8985427ad9742f6`. The packaged and source library hashes are recorded separately.
- Harness: `scripts/benchmarks/phone-humaneval.py`; evaluator: custom isolated grader, isolated in rootless Podman, with tests from the hashed dataset. A whole-response Python Markdown fence is stripped before grading.
- Prompt asks for a complete Python program, rather than the original completion-only HumanEval protocol. Sampling parameters were not specified in the request, so this score is not directly comparable to results using different prompting or sampling.
- Finish reasons: stop: 164.
- Grader failure categories: AssertionError: 17, NameError: 1, SyntaxError: 5, TypeError: 2, unavailable: 2. These describe the first observed exception for each failed case, not necessarily its underlying cause.
- Failed task numbers: 10, 24, 25, 31, 32, 36, 37, 44, 59, 68, 75, 91, 93, 103, 110, 111, 118, 122, 125, 127, 132, 134, 136, 145, 148, 156, 160. Empty task numbers: none.

The [sanitized per-case ledger](s26-humaneval-20261230T224534Z-coder-default.json) contains outcomes, timing, finish reasons and reported token usage; it excludes prompts, generated code and credentials. Ledger SHA-256: `3345cd785599585f483f48a0b1099ea617c0e25d0aa3912bd41a167ae34ff5e8`. The harness records only the final terminal outcome per case if an infrastructure failure was resumed.
