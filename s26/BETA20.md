# Beta 20 · Upstream Callo on Android

Update the same-signed lab app with `adb install -r S26-Beta20.apk`. Leave the existing app installed to keep the models. This beta remains debug-signed.

## What actually runs

On the phone, Chaquopy embeds CPython 3.12, NumPy and the Python sources of [Callo 0.3.2](https://github.com/peculiar-ragdoll/callosum/tree/0089e7ac8fc62b4ec24f83db4ec53bed3c77d4c6). The app invokes upstream `callo.engine.Engine.answer_request` in process. It uses the System One text choice API with three options, zero think budget, one scoring pass and no calibration profile. The Gradle staging step copies upstream modules unchanged from git objects with their LICENSE and NOTICE. Previous lab releases used local Java and Zig scoring. Those timings should be labeled TensorFold measurements.

The adapter in `app/src/main/python/phone_callo.py` gives Callo its own main prompt, TensorFold's template and tokenizer, the fixed Qwen4 A/B/C surface sets and a one-pass ForwardScorer. TensorFold combines template rendering, tokenization and model evaluation. Zig returns prompt token IDs and the 100 highest log probabilities normalized over the whole vocabulary. Upstream Callo chooses the option. LocalFrontier requires the literal winning token, at least 0.50 option mass and a conditional probability of at least 0.75 to take a shortcut. This cutoff is experimental.

The existing Qwen4 allocation, weights, Hexagon prefill and MTP path remain in use. No remote inference, GGUF conversion, Termux process or separate server is required. This integration does not launch the Callo CLI, HTTP proxy or llama-server, implement concurrent slot scheduling, or offer the full media, calibration and deliberation suite.

## Chat controls

**Settings → Model & Performance → Callo quick answers** is on by default. Save changes and start a new chat. The built-in Qwen4 model uses the shortcut on eligible first turns with default instructions. Follow-up turns, matching notes, custom instructions, active MCP chats and Canvas stay on the full agent. A short question can receive a short answer or be handed back to the agent. The model generates open answers in a separate call on the same weights. The decision alone can answer a question with three specified options. For example, enter these five lines in a new chat.

```text
Which number is prime?
A. 21
B. 27
C. 29
Reply with one letter only.
```

The agent retains tool permissions and confirmation. A decision cannot execute a tool. When the Python decision fails in chat, the app falls back to normal generation and shows a notice. The diagnostic pass records failures instead. Direct answers are buffered so a rejected draft never enters the conversation.

Explicit requests for a single JavaScript function can also use a code-first instruction and an early stop at a complete fenced function or a simple balanced function declaration. This is a heuristic. Syntax with comments, template literals or division waits for a fence or normal termination. There is no general grammar enforcement.

## Diagnostic pass

Choose **Diagnostics & About → Diagnostics → Do the test**. Keep the app in the foreground. Share the profile ZIP before rerunning. Beta 19 results remain separate. No remote tool calls are made.

- Measure Python initialization separately and warm the decision prefix. Classify 24 requests with upstream Callo, recording both raw and guarded outcomes. Log version, number of passes, token count, reuse, probabilities and label mass.
- Compare 12 open questions three ways. Use the agent directly, ask Callo to route first, or try a short answer before deciding to defer. Some requests intentionally exercise routing beyond the chat eligibility filter. The report marks eligibility.
- Compare 12 A/B/C tasks with ordinary generation and Callo's one-pass answer with fallback.
- Run eight MultiPL-E HumanEval JavaScript tasks with ordinary generation, completion stopping alone, and completion stopping plus a code-first instruction. Sandbox grading happens outside turn timing.

All 84 turns run Adaptive with a 2048 MiB expert cache. Caps stay fixed within a workload at 96 tokens per answer generation and 192 per coding generation. Handoffs may add a call. The report counts each call, draft tokens, generation stop, total elapsed time, first visible callback and time inside engine calls. Wall time includes harness sampling and logging overhead. The visible callback excludes Android frame rendering. These are isolated first-turn trials with a fixed agent prompt, not concurrent scheduling or a live personal chat.

Run `python3 s26/tools/answer20.py profile.zip` to audit coverage, export the timing CSV and compare paired saved time, pass counts and handoff costs. A failed startup is useful evidence. Keep the original ZIP even when the analyzer refuses an incomplete pass.

## Build and validation

Follow the [native build](README.md) with the pinned engine and Hexagon skeleton. Use Python 3.12 on the build host. Gradle needs Maven Central and the Chaquopy package index on the first build. Set `CALLO_SOURCE` to a local git checkout containing the pinned commit or let Gradle fetch it. Installed packages on the build host are independent of the Python runtime in the APK.

Run `python3 -B s26/tools/test_answer20.py`, Zig tests for `labrow.zig` and the normal Android unit tests. Host fixtures with synthetic distributions exercise the interface. On-device validation of Python imports, bridge calls, actual Qwen4 decisions and timings requires the phone report.
