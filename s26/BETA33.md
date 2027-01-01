## LocalFrontier Beta 33 · Christmas MCP + lab charts

[Signed APK](https://raw.githubusercontent.com/brianreborn/tensorfold-android/downloads-beta33/S26-Beta33.apk) · [ZIP containing APK](https://github.com/brianreborn/tensorfold-android/archive/refs/heads/downloads-beta33.zip) · [SHA256](https://github.com/brianreborn/tensorfold-android/blob/downloads-beta33/SHA256SUMS)

Install over Beta 31/32 with `adb install -r S26-Beta33.apk`. Package `com.thinkoff.tensorfold.lab`, version **0.7.3-beta33** (code 47). Model weights are unchanged.

### What’s new

- **On-device MCP** (`local://python`): `get_current_time`, `read_engine_stderr`, `app_build_info` with adb probe (`MCP_PROBE`) for CI.
- **Christmas lab charts** (stock vs upstream 0.7.3 style vs fork optimized) in diagnostics share and profile ZIP.
- **MCP e2e gate** documented for host adbmcp + zword + local Chaquopy (see [BETA-CHRISTMAS.md](BETA-CHRISTMAS.md)).

### Host MCP verification (before sideload)

```sh
export ADBMCP_ALLOWED_DEVICES=<device-serial>
sh ~/workspace/code-bootstraps-llama.cpp-v1.0.0/scripts/mcp-stack-verify.sh
```

Tiers: adbmcp stdio tools + shell guardrails, zword `adb reverse`, local probe, bootstrap, optional chat UI (**Send once**).

### In app

1. Cold start after bootstrap: toast **MCP bootstrap: enabled get_current_time**.
2. **+ New** → ask for UTC time via `mcp_remote` → **Allow once** or **Allow always**.
3. **Settings → Diagnostics → Do the test** (Beta 31 lab) for full regression; share profile ZIP or **Open performance charts**.

See [BETA31.md](BETA31.md) for agent/LAN API setup. Fork vs upstream: [BETA-CHRISTMAS.md](BETA-CHRISTMAS.md).