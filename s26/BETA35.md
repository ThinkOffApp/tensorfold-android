## LocalFrontier Emmanuel Edition · Beta 35 test guide

Install over Beta 34 with `adb install -r` of the githubDebug APK. Package `com.thinkoff.tensorfold.lab`, version **0.7.3-beta35** (code 49). Model weights are unchanged.

### What’s new

- **Demand-loaded MCP discovery:** the Markdown addendum starts with `list_servers`, `list_tools`, and `search_tools`, each showing its short and fully qualified name. Providers are listed by Name and namespace prefix. `list_tools` accepts either identity; `search_tools` matches both plus tool names. Results include `full_name`, a safe `bare_name` when globally unique, and the complete `input_schema`.
- **Provider visibility and no-tools mode:** disabled or fully denied providers remain in `list_servers`, while their tools are absent from `list_tools` and `search_tools`. Counts retain distinct names seen across tool lists; `?` means none recorded and `0` means a recorded empty list. The global **Tools** switch can turn off built-in and MCP tools together.
- **Saved chat recovery:** reopening a chat that contains the MCP catalog restores its live provider bindings, so tool calls do not fall through to the unknown-tool path after restart.
- **Text handoff:** `ACTION_SEND` puts shared plain text in the composer. `com.thinkoff.tensorfold.extra.DO_SUBMIT=true` submits the text for automated testing.
- **Qwen4 Coder mode:** uses a shorter coding-focused default system prompt and enables visible thinking. User-written system prompts remain intact; changing the mode starts a fresh chat.
- **Local MCP servers:** toggles treat an already-listening loopback port as success (fixes EADDRINUSE after restarts). `adb shell am start -a com.thinkoff.tensorfold.PHONE_MCP_DIAG …` writes `cache/phone-mcp-diag.json`.
- Built-in stdio server `python newtermux_mcp.py`, separable from `local_mcp.py`, with tool `execute`.
- `execute` accepts `background` and `capture`. `capture: false` leaves the output in NewTermux.
- **Settings → MCP servers → Set up NewTermux**. Install, command permission, external-apps dotfile, and Draw over other apps all start off.
- NewTermux itself is not modified.

### In app

1. **MCP servers → Set up NewTermux**. Leave a switch off unless you are turning that permission on.
2. Turn on **Allow this app to run NewTermux commands** and grant RUN_COMMAND when Android asks.
3. Turn on **Allow external apps in NewTermux**. Read the short help, then in the system folder picker open the menu (☰) → **Termux** and allow **NewTermux home** (the folder that contains `.termux`). Not Downloads or Documents. This writes `allow-external-apps` in `~/.termux/termux.properties`; without it every RUN_COMMAND fails.
4. **Local MCP servers** installs and server toggles need steps 2–3 first.
5. Add server command `python`, args `newtermux_mcp.py`.
6. Enable `execute` for a new chat.

### Host checks

```sh
adb shell am start -a com.thinkoff.tensorfold.NEWTERMUX_PROBE -n com.thinkoff.tensorfold.lab/com.thinkoff.tensorfold.ChatActivity
adb shell am start -a com.thinkoff.tensorfold.NEWTERMUX_PROBE --ez coding true -n com.thinkoff.tensorfold.lab/com.thinkoff.tensorfold.ChatActivity
```

The coding probe runs Python and compiles a C program with NewTermux `clang`. VSCodroid stays a separate standalone test in `Documents/vscodroid-standalone`.

### Development lab

1. In **Settings → Advanced settings**, open **Callo tuning**. The defaults accept general choices at 75% and patches at 65%. A valid decision also needs at least 50% combined probability on A, B and C.
2. Adaptive reasoning retries an uncertain choice once below 90%, or when the first pass abstains. Calculations and patches use an 8-token retry for inputs up to 224 tokens. Multiple-choice and yes/no retries use 16 tokens.
3. Turn on **Diagnostics → Do the test**. Review the displayed settings. **Start test** uses those values for this run. Use **Save** in Settings to retain them for chat. The lab also includes fixed comparison and budget trials.
4. Keep the screen open. The lab checks the selected Qwen4 variant first, then the other variant if needed. It verifies manifest sizes and shard mappings before loading. A packed expert cache alone cannot replace the original checkpoint.
5. Compare runs on the same model revision with similar starting thermal status and charging conditions. The lab pauses at severe thermal status and stops at critical status or after five minutes of continuous severe heat.
6. Open the charts or share the profile ZIP. Keep a copy before another run replaces the current development report. Earlier numbered reports remain available. Review diagnostic logs for private information before sharing.

### Open items

- Landscape chat with the keyboard open can hide the send control. The keyboard shows **DONE**, and a typed prompt can sit unsent. Portrait chat is the path for this beta. Landscape send is still open.

See [BETA34.md](BETA34.md) and [BETA-CHRISTMAS.md](BETA-CHRISTMAS.md).
