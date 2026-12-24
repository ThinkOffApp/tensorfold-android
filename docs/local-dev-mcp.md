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

Tensorfold already embeds **Chaquopy**. **`local://`** servers run tools from `app/src/main/python/local_mcp.py` inside the app process (same pattern as Callo’s `phone_callo`). Use **Settings → MCP servers** or host `tensorfold-phone-mcp-bootstrap.sh` with `local://python`. HTTP to a host zword URL is optional; you do not need `adb reverse` for local Python MCP.

**System prompts:** see `docs/chat-tools-framework.md`. **`local://`** → `mcp_remote` wrapper; **HTTP** → real tool names and an addendum that the server may do more than built-in phone tools.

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
- **local://**: `tensorfold-local-mcp-probe.sh` — `adb broadcast` → `cache/mcp-probe.json` (no Rooms / + New UI).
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