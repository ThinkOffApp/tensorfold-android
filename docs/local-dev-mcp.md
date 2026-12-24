# Local development: adbmcp + zword (IDE MCP)

Canonical operator notes (pins, smoke script, env): **`brianreborn/familia`** `docs/local-dev-zword-adbmcp.md`.

Host-side Android access for this repo uses **[adbmcp](https://github.com/yhuangsh/adbmcp)** (`@yhuangsh/adbmcp@0.8.0`, MIT): a thin stdio MCP over the real **`adb`** binary. Pair with **zword** on HTTP for binary work on the same machine.

## Why two MCPs

| MCP | Transport | Role |
|-----|-----------|------|
| **adbmcp** | stdio (IDE/agent launches subprocess) | Device: install APK, push model, logcat, `adb connect`, port forward |
| **zword-mcp** | HTTP `--listen 127.0.0.1:8765` | Host filesystem: analyze ELF/binaries under your store/import roots |

No port conflict: adb MCP never listens on the network.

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

Wire zword in your IDE separately (HTTP URL + bearer token). Do not fold it into the adb stdio server.

## Typical loop (this repo)

1. Build: `sh scripts/gradlew-linux.sh assembleGithubDebug` (after `scripts/build-native.sh`).
2. **adbmcp:** `list_devices` → `install_apk` → `push_file` / `shell` for model dir (see root `README.md` `adb push` + `chmod`).
3. **zword:** inspect engine/native artifacts as needed.
4. **Editor:** edit sources on disk; no agent graph required.

## Smoke

```sh
adb devices -l
npm view @yhuangsh/adbmcp@0.8.0 version
```

With a device authorized, call `list_devices` from your MCP client once to confirm the chain end-to-end.