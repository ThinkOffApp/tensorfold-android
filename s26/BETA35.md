# LocalFrontier Emmanuel Edition · Beta 35 test guide

Download the [Emmanuel Edition test APK and checksum](https://github.com/brianreborn/tensorfold-android/releases/tag/s26-beta35) or use the [githubDebug build](README.md#build-from-this-fork) for version **0.7.3-beta35** (code 49). To upgrade from Beta 34, use the same signing key and install over the existing lab package. Your model weights carry over.

```sh
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk
```

## What to check

- **Coder mode** starts a new Qwen4 chat with thinking enabled. It shortens the default system prompt and preserves custom instructions. Check that you can hide or expand thinking independently of the answer.
- **Tool discovery** starts with `list_servers`, `list_tools` and `search_tools`. Check the [catalog examples](../docs/local-dev-mcp.md) before and after excluding a provider. The provider stays listed, but its tools disappear from both listings and searches. Turn **Tools** off to disable built-in and MCP tools together.
- **Saved chats** restore tool access when reopened. Restart the app, reopen a chat that used MCP and repeat a lookup.
- **Shared text** opens in the composer. For automated submission, add the Boolean extra `com.thinkoff.tensorfold.extra.DO_SUBMIT` to an `ACTION_SEND` intent with type `text/plain`.

## Reasoning controls

Tap the effort level in the status row above the composer to change reasoning for the next message. Choices persist separately by model and mode. Opening the menu or choosing the current value leaves the request and saved preferences unchanged.

| Model | App default | Template options |
|---|---|---|
| Qwen4 and Qwen4 Abliterated | Off in Chat, High in Coder | Off, Low, High, XHigh |
| LFM3-1.7B | Off | Off, On |
| MiniCPM5-2B and MiniCPM5-15B | Off | Off, On |

The thinking safety limit is a separate stop condition. **Inkling 2 Mini is untested.** Its status row has no reasoning control and the app keeps the existing engine behavior.

## Prompts and tool output

Long-press **+ New** to edit the standard instructions or choose a saved template. **Use once** starts a new chat without changing preferences. **Save** stores a named template locally. Check Chat, Coder or both to make it the default for future chats. To go back to the standard prompt, reopen the template, uncheck its default and save.

Tap **System prompt** under the model name to see the base instructions before setup or the system message from the last request. The first ordinary chat turn adds personal setup, model-list instructions and available tool instructions as applicable. Listed Qwen4 variants (including Abliterated) and chats with MCP, phone control or external connectors also get a reminder to ask the named operator before accessing unfamiliar networks or risking a security compromise. Omitting the reminder in a template changes the wording only. It grants no permissions. Check the prompt before sharing chats. External OpenAI clients supply their own messages.

In **Settings → Chat & coding options**, change **Tool display** from **Formatted** to **Raw**. Open a tool call, copy the result and reopen the saved chat. Check that the full name, compact JSON arguments and result are present. Raw preserves stored result text, including whitespace. The app has already parsed the arguments, so their original spacing is unavailable. Changing display leaves model input, approval requirements and thinking visibility alone.

## In app

1. Open **Settings → Phone tools → MCP servers → Local MCP servers and setup**. If needed, choose **Get NewTermux APK**, follow the installation prompts and open NewTermux once.
2. Choose **Configure NewTermux permissions**. Turn on **Allow this app to run NewTermux commands** and grant the Android permission when prompted.
3. Turn on **Allow external apps in NewTermux**. In the folder picker, open **☰ → Termux** and select the NewTermux home folder containing `.termux`. This lets the app set `allow-external-apps` in `~/.termux/termux.properties`.
4. Return to **Local MCP servers**. Install the packages you need and switch on each service. For adbmcp, first confirm that `adb devices` **inside NewTermux** lists the intended device.
5. For Android downloads, choose **Install Termux:API for NewTermux** and [confirm the companion installation](../docs/local-dev-mcp.md#android-downloads-in-newtermux). Skip this step for ordinary shell commands.
6. In **MCP servers**, check **Baseline providers** for registration. Start a chat and call `list_tool_providers`, then `list_tools` with `{"name":"termux"}` to check the available Termux tools.

## Host checks

```sh
adb shell am start -a com.thinkoff.tensorfold.NEWTERMUX_PROBE -n com.thinkoff.tensorfold.lab/com.thinkoff.tensorfold.ChatActivity
adb shell am start -a com.thinkoff.tensorfold.NEWTERMUX_PROBE --ez coding true -n com.thinkoff.tensorfold.lab/com.thinkoff.tensorfold.ChatActivity
```

The coding probe runs Python and compiles a C program with NewTermux `clang`. VSCodroid stays a separate standalone test in `Documents/vscodroid-standalone`.

## Development lab

1. In **Settings → Advanced settings**, open **Callo tuning**. The defaults accept general choices at 75% and patches at 65%. A valid decision also needs at least 50% combined probability on A, B and C.
2. Adaptive reasoning retries an uncertain choice once below 90%, or when the first pass abstains. Calculations and patches use an 8-token retry for inputs up to 224 tokens. Multiple-choice and yes/no retries use 16 tokens.
3. Turn on **Diagnostics**, then choose **Do the test**. Review the displayed settings. **Start test** uses those values for this run. Use **Save** in Settings to retain them for chat. The lab also includes fixed comparison and budget trials.
4. Keep the screen open. The lab checks the selected Qwen4 variant first, then the other variant if needed. It verifies manifest sizes and shard mappings before loading. A packed expert cache alone cannot replace the original checkpoint.
5. Compare runs on the same model revision with similar starting thermal status and charging conditions. The lab pauses at severe thermal status and stops at critical status or after five minutes of continuous severe heat.
6. Open the charts or share the profile ZIP. Keep a copy before another run replaces the current development report. Earlier numbered reports remain available. Review diagnostic logs for private information before sharing.

## Test limits

These results apply to the published Beta 35 build. The [A57 development results](../docs/a57-validation.md) cover later shader changes under the same displayed version.

- Coder mode is available on the two Qwen4 variants. Dense models use a 4K context. The larger dense settings from earlier builds exceeded the shader limit.
- In pre-release testing on two Galaxy A57 devices, LFM3-1.7B and MiniCPM5-2B missed all 24 exact-answer checks across plain and profile-guided Vulkan. Treat the reasoning controls as experimental. Both paths use the GPU.
- Avoid MiniCPM5-15B stress tests on these phones. Android restarted on one device during a load after the network stack died. The cause is unresolved. The paired benchmark excludes 15B.
- A remote S26+ coding test issued a file read but timed out on the next turn after 600 seconds. Multi-turn tool completion still needs validation.


In landscape, the keyboard can cover **Send**. **Done** may leave the prompt in the composer. Rotate to portrait and tap **Send**.

See [BETA34.md](BETA34.md) and [BETA-CHRISTMAS.md](BETA-CHRISTMAS.md).

## Test Connect with a client-owned function

Ask one short question in the app after installing to run the GPU check. Wait for the answer, then enable Server mode on a trusted network. Set `OPENAI_API_KEY` in your environment to the server key. Use your server URL and the model ID from `/v1/models`.

```sh
python3 scripts/test-connect-tools.py http://PHONE:8765/v1 qwen4-listed
```

The client requires a streamed call to `get_test_code`, generates a fresh random value after the call, then submits it with the matching call ID. The non-streamed answer must contain exactly that value. No code from the model runs. See the [Connect function contract](../connect/README.md#client-functions-on-android) for a request example.

On the S26+ with Qwen4 Listed, the merged build passed this round trip. A second test forced a named `read_file` call for a synthetic Python file. The answer kept the randomized function name and changed subtraction to addition. Its parsed syntax tree matched the expected edit. The longer coding session described above remains unverified on this build.
