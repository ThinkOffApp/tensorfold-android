# Local development: adbmcp + zword (IDE MCP)

Canonical operator notes (pins, smoke script, env): **`brianreborn/familia`** `docs/local-dev-zword-adbmcp.md`.  
**One-shot host install:** `brianreborn/code-bootstraps-llama.cpp` → `sh scripts/android-local-dev-installer.sh --tensorfold-repo "$(pwd)" --install-grok`.

Host-side Android access for this repo uses **[adbmcp](https://github.com/yhuangsh/adbmcp)** (`@yhuangsh/adbmcp@0.8.0`, MIT): a thin stdio MCP over the real **`adb`** binary. Pair with **zword** on HTTP for binary work on the same machine.

## Why two MCPs on the host

| MCP | Transport | Role |
|-----|-----------|------|
| **adbmcp** | stdio (IDE/agent launches subprocess) | Device: install APK, push model, logcat, `adb connect`, port forward |
| **zword-mcp** | HTTP `--listen 127.0.0.1:8765` | Host filesystem: analyze ELF/binaries under your store/import roots |

No port conflict: adb MCP never listens on the network.

## On-device MCP (in the lab app)

Tensorfold already embeds **Chaquopy**. On-device MCP uses the same config shape as Claude, Cursor, Grok, and MCP Inspector: a stdio server is **`command`** + **`args`**, an HTTP server is **`url`**. The built-in phone servers are `{"command":"python","args":["local_mcp.py"]}` and `{"command":"python","args":["newtermux_mcp.py"]}`. They run in-process from `app/src/main/python/` (same pattern as Callo’s `phone_callo`). `newtermux_mcp.py` is separable and can also run as stdio. It exposes `execute` with `background` and `capture`. NewTermux permissions start off and are requested only from **MCP servers → Set up NewTermux**.

**MCP servers → Phone MCP servers** installs and starts three existing servers inside NewTermux. Each switch starts off. The app does not reimplement them.

| Server | Upstream | URL |
|-----|-----|-----|
| socket | [cinit/mcp-socket](https://github.com/cinit/mcp-socket) `2199886`, `--allow-private-network` | `http://127.0.0.1:8000/mcp` |
| adb | [`@yhuangsh/adbmcp@0.8.0`](https://github.com/yhuangsh/adbmcp) `--http` | `http://127.0.0.1:3331/mcp` |
| Termux | [termuxgpt/termux-mcp](https://github.com/termuxgpt/termux-mcp) `0.15.0` `termux-native-mcp` | `http://127.0.0.1:8081/mcp` |
| zword | [brianreborn/zword](https://github.com/brianreborn/zword) `30b3688` `zword-mcp --listen` | `http://127.0.0.1:8765/mcp` |

`adbmcp` starts only when NewTermux `adb devices` lists a device. The host wireless connection is a different adb server. Use **Settings → MCP servers** or host `tensorfold-phone-mcp-bootstrap.sh`. Bootstrap accepts `mcpServers` (and VS Code’s `servers`). HTTP to a host zword URL is optional; you do not need `adb reverse` for local Python MCP.

**System prompts:** see `docs/chat-tools-framework.md`. The full suite is always dispatchable; `McpSettings.planLabTools` fits schemas into `lab_tools` under the on-device prompt budget (overflow points at `local_describe_mcp_tool`). `McpSettings.prompt` is a header only (no duplicate tool list). Built-in `AgentTools.systemBlockOpenMcp` drops the long phone-tool catalog while MCP is on.

**Settings catalog:** opening **MCP servers** registers the built-in stdio servers and the four phone HTTP URLs. Every tool is enabled unless the user excludes a server or blocks tools on that server. Debug probe: `adb shell am start -a com.thinkoff.tensorfold.MCP_SUITE_PROBE -n com.thinkoff.tensorfold.lab/com.thinkoff.tensorfold.ChatActivity` then `run-as` `cache/mcp-suite-probe.json`.

## Environment

```sh
export ADB_PATH="${ADB_PATH:-$HOME/Android/Sdk/platform-tools/adb}"
export ADBMCP_ALLOWED_DEVICES="<serial>"   # recommended: from `adb devices -l`
```

Node **≥ 20** and platform-tools **adb** on the host (angel: `scripts/setup-android-env.sh`, `scripts/gradlew-linux.sh`).

## Grok Build / Cursor (example)

```json
{
  "mcpServers": {
    "adb": {
      "command": "npx",
      "args": ["-y", "@yhuangsh/adbmcp@0.8.0"],
      "env": {
        "ADB_PATH": "/home/green/Android/Sdk/platform-tools/adb",
        "ADBMCP_ALLOWED_DEVICES": ""
      }
    }
  }
}
```

Use an absolute `ADB_PATH`. Set `ADBMCP_ALLOWED_DEVICES` to your phone serial when more than one device can attach.

## zword (parallel)

```sh
cd ~/workspace/zword
./target/release/zword-mcp --listen 127.0.0.1:8765 \
  --store /path/to/store --import-root /path/to/samples \
  --cors-origin http://127.0.0.1:8765
```

Wire zword in your IDE or **llama-ui** separately (HTTP URL + bearer token). llama-ui on port **3000** needs matching zword `--cors-origin` (see code-bootstraps `docs/zword-cors-agents.md`) or use llama-server **MCP cors-proxy**. Do not fold zword into the adb stdio server.

Installer **restricted** profile includes `run-as ` for debug app cache without **NewTermux**; opt-in **dev-full** clears prefix allowlist (`ADBMCP_PROFILE=dev-full`). **VSCodroid** Copilot harness is on-device file/terminal work; adb MCP runs on the host — see code-bootstraps `docs/vscodroid-copilot-harness.md`.

### Verify MCP stack (adb-critical)

On the host with a device serial:

```sh
export ADBMCP_ALLOWED_DEVICES=<serial>
sh ~/workspace/code-bootstraps-llama.cpp-v1.0.0/scripts/mcp-stack-verify.sh --skip-ui
```

- **adbmcp**: `adbmcp-android-dev-validate.sh` (shell prefixes, `run-as`).
- **stdio python**: `tensorfold-local-mcp-probe.sh` — `adb` `MCP_PROBE` → `cache/mcp-probe.json` (no Rooms / + New UI).
- **zword**: `zword-adb-reverse-verify.sh` — host listener + `adb reverse` when device has `curl`.

Full chat UI path: `mcp-stack-verify.sh` without `--skip-ui` (taps **+ New**, not ‹ Rooms).

## Typical loop (this repo)

1. Build: `sh scripts/assemble-github-debug.sh` (or `--skip-native` when `jniLibs/arm64-v8a/` already has `libtensorfold_*.so` and `libhmx_prefill_skel.so`; SM8850 lab builds fail `verify-hmx-packaging.sh` without the skel).
2. **adbmcp:** `list_devices` → `install_apk` → `push_file` / `shell` for model dir (see root `README.md` `adb push` + `chmod`).
3. **zword:** inspect engine/native artifacts as needed.
4. **Editor:** edit sources on disk; no agent graph required.

## Smoke

```sh
adb devices -l
npm view @yhuangsh/adbmcp@0.8.0 version
```

**Typing into chat from adb:** `input text` uses `%s` for spaces, not `%20`. URL-style escapes appear literally in the message field. See code-bootstraps `docs/android-local-dev-stack.md` and `scripts/adb-input-text.sh`.

With a device authorized, call `list_devices` from your MCP client once to confirm the chain end-to-end.