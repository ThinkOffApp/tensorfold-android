## LocalFrontier Beta 31 · S26+ maintenance build

[Signed APK](https://raw.githubusercontent.com/brianreborn/tensorfold-android/downloads-beta31/S26-Beta31.apk) · [ZIP containing APK](https://github.com/brianreborn/tensorfold-android/archive/refs/heads/downloads-beta31.zip) · [SHA256](https://github.com/brianreborn/tensorfold-android/blob/downloads-beta31/SHA256SUMS)

Use the links above for installation. GitHub's automatic source archives contain source code. Install over Beta 30 with Android or `adb install -r S26-Beta31.apk`. The lab package ID and signing identity are unchanged. Model files are separate.

### Use a normal agent

1. Select Qwen4 and send a regular chat question to finish the GPU check. Enable **Settings → Server mode (LAN API)** on a trusted network. The connection uses HTTP and a Bearer key. Keep the key private and turn the server off when finished.
2. Select an OpenAI-compatible **Chat Completions** provider. Use the displayed base URL, such as `http://PHONE_IP:8765/v1`, the server key as the API key and model `qwen4-35b-a3b`. Diagnostics are unnecessary.
3. The client supplies function tools and handles execution and permissions. The phone returns function calls and accepts matched tool results. Tool-enabled streaming buffers the answer before emitting a complete delta. Use text messages and tool_choice auto or none. Named or required choices, images and the Responses API are unsupported. Keep tool schemas small enough for the 4096-token context. Validate arguments in the client.
4. For an optional check, install the Python openai package, set LF_BASE_URL and LF_KEY and run `python3 s26/tools/agent31.py`. It tests streamed and ordinary replies and supplies a fixed report. No commands from the model are executed.

Eligible single questions use the chat shortcuts. With tools enabled only local reads, patch selection and explicit choices are eligible. A single matching tool result may satisfy a specific field request. Custom system prompts and longer histories stay with full generation. The explicit [System 1 RPC](BETA21.md) remains available for direct A/B/C scoring.

### Maintenance

- Arithmetic and patch retries retain an accepted initial answer when the retry agrees and only its confidence falls below the acceptance floor. Disagreements and invalid readouts do not get this override. Thresholds and hardware settings are unchanged.
- Technical statistics are hidden with diagnostics off. Under **Settings → About → Advanced settings**, enable **Diagnostics** for engine logs, tests and report sharing. Advanced settings also contains model tuning. Logs can include sensitive text.
- Verification included 71 Android unit tests, eight Python tests and an OpenAI Python client against the host HTTP server with simulated inference. Real phone inference, tool selection and visual layout still need device testing.
