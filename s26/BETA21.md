# Beta 21 · On-device scheduling and reasoning

Install over a same-signed lab build with `adb install -r S26-Beta21.apk`. Keep the installed app and its model directory. The package is `com.thinkoff.tensorfold.lab`, version code 34.

## What runs

The phone runs the unmodified Callo 0.3.2 Python modules staged at commit `0089e7ac8fc62b4ec24f83db4ec53bed3c77d4c6`. TensorFold uses the existing Qwen4 weights, Vulkan backend and Hexagon prefill. LocalFrontier retains chat history, tool permissions and MCP. No additional model or external inference service is needed.

Callo's SlotRouter assigns logical slot 0 to decisions and slot 1 to the agent. Callo's Section provides a shared/exclusive decision gate and a separate FIFO gate for the one physical engine. A deliberate decision keeps the gate across template rendering, generation and readout. An active generation finishes before another scheduled request runs. There is no mid-generation preemption or simultaneous model execution. The gate timeout is 45 seconds per acquisition. EngineBridge still protects other app operations. Chat can fall back to ordinary generation on Callo failure.

**Settings → Model & Performance → Callo quick answers** starts enabled. **Callo reasoning** defaults off pending measurement. Switch it on to allow 16 reasoning tokens on eligible A/B/C questions in a new chat. See [the example and eligibility rules](BETA20.md). Open questions retain fast routing. Active MCP chats use the full agent.

For positive budgets upstream Engine.answer_request invokes answer_deliberate. The adapter uses Qwen4's actual thinking template, a greedy sampler and a single A/B/C readout with no calibration. The native call fuses trace generation and final scoring to avoid re-prefill. Python checks the complete scored token sequence against Callo's computed prefix, including forced, natural and EOS closure. The adapter omits trace text. Prompt plus budget and one close token must fit 240 tokens. This is a limited text integration. Media, arbitrary question sets and the llama-server proxy are outside this build.

## Connect

Use the same Connect grant or Server mode Bearer key as chat. POST the following JSON to `/v1/systemone` on the existing server. Use exactly one question named decision. The optional integer think_budget ranges from 0 through 32. The response is Callo's answer body with model, answers and usage. The endpoint cannot invoke tools.

```json
{"state":"Which number is prime?","questions":{"decision":{"type":"choice","criteria":{"A":"8","B":"11","C":"15"}}},"think_budget":16}
```

## Measure

Under **Diagnostics & About**, enable **Diagnostics** and tap **Do the test**. Keep the phone in the foreground and avoid serving other requests. Share the profile ZIP before the next run. The older reports remain separate.

The [Beta 20](BETA20.md) schedule remains first, with 24 routes, 84 turns, a 2048 MiB expert cache and caps of 96 tokens for answers and 192 for JavaScript. The new tail alternates which budget goes first on 12 matched choice questions. It records raw accuracy, accepted decisions, elapsed time, actual generated tokens, close type and prefix reuse. Positive budgets include the template/tokenization call. The on/off comparison measures the total feature cost, including different template prefixes and the unpadded continuation path. A second worker then queues a real decision while the agent holds the device for a short generation. This is one functional contention probe, not a throughput estimate.

Run `python3 s26/tools/answer20.py LF-beta21.zip` on a profile ZIP. It audits both versions. Failures and interrupted runs require inspection of lab.txt. To test the adapter on a host with the pinned Callo dependencies, run `PYTHONPATH=app/src/main/python:app/build/callo-src python3 s26/tools/test_phone21.py`. These synthetic score fixtures do not measure phone performance.
