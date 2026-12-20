# Beta 24 · Shared prompt checkpoint

Install over the same-signed lab package with `adb install -r S26-Beta24.apk`. Enable Diagnostics, tap **Do the test** once and share the profile ZIP. No model conversion is required. The lab fixes the expert allocation at 1024 MiB and verifies the actual 1092 slots. On the S26+ the automatic cache is capped at 1024 MiB when memory-based sizing applies. Explicit preferences remain in effect outside the lab.

## Native behavior

Normal chunked MTP generation first tries an exact extension of the live conversation. For prompts of at least 272 tokens it can also resume a single in-memory checkpoint. On a miss the engine splits prefill at the largest multiple of 64 up to the prompt length minus 16, capped at 1024. A 614-token prompt therefore saves 576 tokens. The first token after that boundary must match too because MTP consumes it during prefill. A shorter matching prefix cannot recover part of the saved recurrent state.

The checkpoint saves the active recurrent and convolution banks, PLE tail, all live attention keys and values, MTP keys and values, saved hidden state, token IDs and positions. It is released with the engine. It consumes extra host RAM and can add first-use cost. Callo decisions retain their separate checkpoints. No model weights are duplicated. The two queue probes remain serialized. This build does not implement mid-generation preemption.

## Measurement

The first 39 checks repeat the previous routing, coding and decision suite at 1 GiB. Check 40 uses service logs and JavaScript evaluation. Each workload starts with one checkpoint creation, then four pairs of identical questions in alternating order with restoration enabled or bypassed. A deliberate Callo request runs between pairs two and three. The bypass performs ordinary prefill while leaving the checkpoint available. An early edit must invalidate the saved prefix. A follow-up uses the actual edited response. Both edit and follow-up have controls. Full chat extension remains available in both modes. These are static fixtures and do not execute shell commands.

Run `python3 s26/tools/answer24.py LF-beta24.zip`. Compare the eight paired latencies, exact answer matches, correctness, setup cost, memory and thermal drift. Check the raw report for MTP acceptance and Hexagon chunk counts. A successful structural audit alone does not establish speedup or answer parity. A host test with synthetic buffers runs via `zig test -lc s26/TensorFold/vulkan_m1/check_shared.zig`.
