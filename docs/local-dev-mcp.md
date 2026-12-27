# Local MCP servers and development tools

## On-device MCP (in the lab app)

Follow the [NewTermux setup guide](../s26/BETA35.md#in-app) to install and start local services. The built-in provider runs in the app. The other four run in NewTermux and listen on `127.0.0.1` at the ports below. Each HTTP endpoint uses the path `/mcp`.

| Namespace prefix | Name | Description | Port | Observed tools |
|---|---|---|---:|---:|
| `localfrontier__` | LocalFrontier Emmanuel Edition | App status, diagnostics and discovery | — | 6 |
| `socket__` | [cinit/mcp-socket](https://github.com/cinit/mcp-socket) | TCP connections, including persistent sessions | 8766 | 10 |
| `adbmcp__` | [yhuangsh/adbmcp](https://github.com/yhuangsh/adbmcp) | Devices listed by ADB inside NewTermux | 8767 | 37 |
| `termux__` | [termuxgpt/termux-mcp](https://github.com/termuxgpt/termux-mcp) | Termux APIs | 8768 | 84 |
| `zword__` | [brianreborn/zword](https://github.com/brianreborn/zword) | Documents and binaries in the import folder | 8769 | 171 |

These example counts came from device probes with mcp-socket `2199886`, adbmcp `0.8.0`, termux-mcp `0.15.0` and zword `30b3688`. The app remembers distinct tool names seen for each provider, including tools later disabled or denied. A question mark means no list has arrived. Zero means the recorded list was empty.

### Find a tool

The initial prompt lists the discovery functions and registered providers. Full argument definitions load on demand.

| Qualified name | Unqualified name | Example arguments | Result |
|---|---|---|---|
| `localfrontier__list_servers` | `list_servers` | `{}` | Registered providers, including excluded providers |
| `localfrontier__list_tools` | `list_tools` | `{"name":"adbmcp"}` | Available tools for one provider. Use `{}` for all providers. |
| `localfrontier__search_tools` | `search_tools` | `{"name":"*__list_devices"}` | Available tools matching the name pattern |

For `list_servers` and `list_tools`, `name` optionally filters by provider name or namespace. Forms such as `adbmcp`, `adbmcp__`, `adbmcp__*` and `adbmcp*` select the same provider. Omit `name` or pass `{}` to list all providers or tools.

For `search_tools`, `name` optionally matches a tool's unqualified name, qualified name, provider name or namespace. A bare `foo`, `*foo`, `__foo` and `*__foo` can all find a tool named `foo`. `description` optionally matches the published description. Patterns ignore case; `*` matches any text and `?` matches one character. If both filters are supplied, both must match.

Call the returned `full_name` with the arguments described by `input_schema`. Use `bare_name` only when it is globally unique. The prompt shows `—` for an ambiguous name and `?` when discovery is incomplete. Repeat discovery if the catalog changes. See [how chat routes tools](chat-tools-framework.md).

### Check the catalog from ADB

```sh
adb shell am start -a com.thinkoff.tensorfold.MCP_SUITE_PROBE -n com.thinkoff.tensorfold.lab/com.thinkoff.tensorfold.ChatActivity
adb shell run-as com.thinkoff.tensorfold.lab cat cache/mcp-suite-probe.json
```

Wait for the probe to finish before reading its report. For custom providers, use `command` and `args` for stdio or `url` for HTTP. The bootstrap script accepts `mcpServers` and VS Code’s `servers` format. The app uses `newtermux_mcp.py` internally to start and check services. Register only the Termux provider shown above for Termux APIs.

## Host tools

An IDE can launch adbmcp over stdio and connect to zword over HTTP. The host has its own ADB device list. Pairing a phone with the host does not pair it with NewTermux.

For the optional host installer, see `scripts/android-local-dev-installer.sh` in `brianreborn/code-bootstraps-llama.cpp` and `docs/local-dev-zword-adbmcp.md` in `brianreborn/familia`.

## Environment

```sh
export ADB_PATH="${ADB_PATH:-$HOME/Android/Sdk/platform-tools/adb}"
export ADBMCP_ALLOWED_DEVICES="SERIAL"   # recommended: from `adb devices -l`
```

Install Node.js 20 or later and Android SDK Platform Tools on the host. Replace `SERIAL` with a device from `adb devices -l`.

## Grok Build / Cursor (example)

```json
{
  "mcpServers": {
    "adb": {
      "command": "npx",
      "args": ["-y", "@yhuangsh/adbmcp@0.8.0"],
      "env": {
        "ADB_PATH": "/path/to/Android/Sdk/platform-tools/adb",
        "ADBMCP_ALLOWED_DEVICES": "SERIAL"
      }
    }
  }
}
```

Use an absolute `ADB_PATH`. Set `ADBMCP_ALLOWED_DEVICES` to your phone serial when more than one device can attach.

## Run zword on the host

```sh
cd ~/workspace/zword
./target/release/zword-mcp --listen 127.0.0.1:8769 \
  --store /path/to/store --import-root /path/to/samples \
  --cors-origin http://127.0.0.1:8769
```

Configure zword as a separate HTTP server in your IDE or **llama-ui** using its URL and bearer token. llama-ui on port **3000** needs matching zword `--cors-origin` (see code-bootstraps `docs/zword-cors-agents.md`) or use llama-server **MCP cors-proxy**. Do not fold zword into the adb stdio server.

The installer’s **restricted** profile allows `run-as` for the debug app’s cache. Setting `ADBMCP_PROFILE=dev-full` removes the command prefix restrictions. For on-device editing, see `docs/vscodroid-copilot-harness.md` in the code-bootstraps repository.

## Verify the host installation

On the host with a device serial:

```sh
export ADBMCP_ALLOWED_DEVICES=SERIAL
sh ~/workspace/code-bootstraps-llama.cpp-v1.0.0/scripts/mcp-stack-verify.sh --skip-ui
```

- **adbmcp**: `adbmcp-android-dev-validate.sh` (shell prefixes, `run-as`).
- **stdio python**: `tensorfold-local-mcp-probe.sh` — `adb` `MCP_PROBE` → `cache/mcp-probe.json` (no Rooms / + New UI).
- **zword**: `zword-adb-reverse-verify.sh` — host listener + `adb reverse` when device has `curl`.

Full chat UI path: `mcp-stack-verify.sh` without `--skip-ui` (taps **+ New**, not ‹ Rooms).

For device tests, use the [accessibility harness](../README.md#device-tests). To send a prompt from ADB, use the [plain-text intent](../s26/BETA35.md#what-to-check). If you use `adb shell input text`, encode spaces as `%s`. Android inserts `%20` literally.

## Distinguish a failed lookup from an empty match

When a provider fails to load, discovery returns the available tools alongside `"incomplete": true` and an `errors` object keyed by namespace prefix or `catalog`. Check that provider before concluding a tool is missing. Use qualified names while the catalog is incomplete. A successful search with no matches returns an empty `tools` array without this warning.

An MCP execution error appears in the tool result. Transport failures stop the turn and report the exception type. The app omits raw connection exceptions because they can contain credentials. A non-text result without structured data displays an explanation.
