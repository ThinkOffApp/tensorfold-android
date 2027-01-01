# S26+ HumanEval, 2026-12-30

One sample per task, graded against the HumanEval tests: **145/164 passed (88.41%)**; 19 failed, 0 empty. This is a single-sample result, not a repeated-sampling estimate or a coding-agent benchmark.

- Model alias: `qwen4-coder`; reasoning effort: `low`; maximum output: `server default (advertised: 16384)` tokens.
- Device: Galaxy S26+; installed Android GitHub lab build. The exact source commit of the installed APK was not independently recorded.
- Dataset SHA-256: `b796127e635a67f93fb35c04f4cb03cf06f38c8072ee7cee8833d7bee06979ef`.
- APK SHA-256: `9b20dcd64c8eb1f48f8255ccb8c964470c2647a8bcbb5941fd763e8066a0192c`.
- Installed packaged native library SHA-256: `794f4ee9f003799191315bc155ac3d661d851a2336ebdc02b0e809280a267446`.
- Pre-packaging source native library SHA-256: `8ce9669c84eb8bf75d431c26ac103730abae581ebbad7a2ac8985427ad9742f6`. The packaged and source library hashes are recorded separately.
- Harness: `scripts/benchmarks/phone-humaneval.py`; evaluator: openai/human-eval b9453e8f1865df0a0057a1383767caa400acfbcf timeout=3s, isolated in rootless Podman, with tests from the hashed dataset. A whole-response Python Markdown fence is stripped before grading.
- Prompt asks for a complete Python program, rather than the original completion-only HumanEval protocol. Sampling parameters were not specified in the request, so this score is not directly comparable to results using different prompting or sampling.
- Finish reasons: length: 1, stop: 163.
- Grader failure categories: unavailable: 19. These describe the first observed exception for each failed case, not necessarily its underlying cause.
- Failed task numbers: 31, 32, 37, 55, 64, 71, 74, 77, 89, 91, 103, 111, 118, 125, 130, 132, 134, 145, 160. Empty task numbers: none.

The [sanitized per-case ledger](s26-humaneval-20261231T194129Z-qwen4-coder-low-null.json) contains outcomes, timing, finish reasons and reported token usage; it excludes prompts, generated code and credentials. Ledger SHA-256: `cb1981b087e0a4d358aca09560194ed4557e82ac343ad9a241fdbc24b1e57308`. The harness records only the final terminal outcome per case if an infrastructure failure was resumed.
