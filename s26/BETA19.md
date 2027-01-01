# LocalFrontier Beta 19

Install the matching signed update over Beta 18 using `adb install -r S26-Beta19.apk`. Keep the current installation to preserve local models and encrypted MCP server entries. This remains a debug-signed beta.

## Chat

Under **Settings → Model & Performance → Qwen4 decoding**, select a mode and save. Changing modes starts a new chat. On compatible Qwen4 MTP decode all three modes use feedback prefetch at depth four and keep every residual stream active. The previous beta switch migrates to Adaptive when enabled and Maximum fidelity when disabled. The existing cache, quantization and Hexagon settings remain independent.

| Mode | Routed experts per token |
|---|---|
| Adaptive (default) | Keep at least four, adding experts until reaching 85% of the original top-eight weight or all eight |
| Performance | Keep four. This can change answers and reduce accuracy |
| Maximum fidelity | Keep all eight at the current weight precision |

Reduced sets are renormalized. The shared expert remains in use. Normal chat skips benchmark route hashing. The old stream suppression and resident substitution trials are outside these three modes.

MCP remains available under **Capabilities & Connect → MCP servers** independently of Phone tools and Diagnostics. Select a saved server, enable an operation and start a new regular chat. Each call needs approval. See [Beta 18](BETA18.md) for transport and storage details.

## One pass

Enable **Diagnostics & About → Diagnostics → Do the test**. Keep the screen open and share the profile ZIP after completion. This replaces the previous Beta 19 report only. Use `python3 s26/tools/final19.py profile.zip` to check coverage and export CSV tables.

Each mode gets six article prompts (256-token cap), six shell-output prompts (96) and eight MultiPL-E HumanEval JavaScript problems (192). Each group of six uses all six mode orders. The extra two tasks rotate the starting mode. They test shortest palindrome construction and counting overlapping matches. JavaScript grading runs in the Android sandbox when available. Unavailable grading is marked unscored. The subset is exploratory. EOS can shorten an answer.

Shell scoring tracks ordered PIDs independently of a strict plain integer-array format. Ordered PIDs can be recovered from fenced JSON or PID objects. Extra or out-of-order PIDs fail the content check. Both checks must pass for full credit.

One chat warmup and one compact routing warmup precede 48 timed decisions on 24 requests. Both scoring paths reuse the same 87-token prefix, alternate first position, and use threshold 14. Report raw predictions separately from the result after uncertain classifications fall back to the main model. These are diagnostic classifications only. They neither generate a direct answer nor execute external tools. Regular chat continues to use the LocalFrontier harness.

The 60 generations use a fixed 2048 MiB cache and disable prompt reuse. The suite checks for one engine initialization, Hexagon use, no HMX fallback and 110 allocation records. Different outputs are reported separately from execution errors.
