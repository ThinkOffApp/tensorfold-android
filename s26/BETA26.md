# Beta 26 · Stop and resume on one Qwen4 engine

Install with `adb install -r S26-Beta26.apk` over the same-signed lab package. Under Settings → Diagnostics & About enable Diagnostics, select **Do the test**, keep the app open and share the **Beta 26** ZIP. Check for 46 tests. The [Beta 25 memory policy](BETA25.md) stays in effect.

## What changes

A chat or test owns a cancellation signal while queued and while generating. The adapter passes it to upstream Callo 0.3.2 Section.acquire and rechecks after acquisition. An already free section may grant entry without checking cancellation. The Java dispatch lock pairs the active request with native Stop. The engine checks cancellation at prefill layer boundaries once the previous layer's device work has finished. A partial prefill is discarded. Hardware work in flight can still delay Stop. Stopping the client cannot undo an external tool action.

One fast, zero-thinking-budget Callo decision may interrupt a compatible Fast mode Qwen4 generation. The decision keeps its upstream slot while the current Vulkan owner executes the readout. The owner's native stack retains its draft and output cursor. The temporary checkpoint protects the active recurrent and convolution banks, PLE tail and the attention range the short decision can overwrite. The MTP cache stays in place. The extra scratch buffer is outside the 512 MiB prompt pool. Longer decisions and unavailable handoffs follow normal scheduling. This is cooperative preemption with a single pending slot.

When Server mode or local app grants allow competing requests, normal chat limits prefill chunks to 128 tokens. This gives more opportunities to yield and can increase total prompt time. Only the paired preemption probes use this change in the lab. Both arms have the same slice size and token limit.

## Measurement

Checks 3–6 cancel a queued decision, stop a running prefill, interrupt prefill and interrupt decode. Each resume probe compares the final answer and token count against a serial control and compares the decision choice with the ordinary readout. A serialized fallback cannot pass as an interrupt. Checks 7–46 cover routing, coding, ordinary queue waits, paired checkpoint hits, switching, eviction and trim. Earlier queue probes intentionally wait for the owner to finish. Use RESUME26 and LAB_YIELD for priority timings. The single samples demonstrate functionality and cannot establish tail latency.

Run `python3 s26/tools/answer26.py results.zip`. The reader checks both lab.txt and prefill.txt. Host tests include test_priority26.py with the packaged Python modules, and Zig tests in handoff.zig and check_shared.zig.

## Prior art and scope

* [ConServe §4.3](https://arxiv.org/abs/2410.01228) uses layer boundaries for responsive interruption. A hybrid recurrent model needs consistent layer positions to resume. Beta 26 can cancel at a layer and resumes only at a complete chunk or decode boundary. [Sarathi-Serve](https://arxiv.org/abs/2403.02310) motivates balancing prefill chunk size against latency.
* [llama.cpp](https://github.com/ggml-org/llama.cpp/blob/master/include/llama.h) exposes partial and on-device sequence snapshots. [LMCache](https://arxiv.org/abs/2510.09665) handles KV movement between engines. Neither interface establishes compatibility for this model's recurrent banks, token positions, PLE and speculative state. A cross-engine experiment should first check matching weight, tokenizer, layout, precision and position conventions and compare resumed logits and output tokens.
* [Plato’s Key](https://hazyresearch.stanford.edu/static/posts/2026-11-25-platos-key/platos_key.pdf) fits a rotation and scale for hidden-state substitution. It reports 40.3% median cross-model factual transfer on a single entity token versus 56.5% within-model. Its evaluation leaves open full conversational continuation. [Universal Neuralese](https://arxiv.org/abs/2612.08683) extends alignment to a learned KV translator for agent messages.
* [LatentPort](https://arxiv.org/abs/2609.25053) is closer to this hybrid architecture. It combined translated attention KV with direct recurrent and convolution state reuse on one Qwen3.5 4B to 9B pair. Teacher-forced continuation still missed its near-native target. [CrossReplay](https://arxiv.org/abs/2612.10955) uses sparse hidden anchors to reconstruct recurrent state. These are candidates for approximate cross-model experiments. Beta 26 keeps the exact same Qwen4 weights and one engine.
