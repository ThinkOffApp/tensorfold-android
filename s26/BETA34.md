## LocalFrontier Beta 34 · MCP approval and open tool prompt

Install over Beta 33 with `adb install -r` of the githubDebug APK. Package `com.thinkoff.tensorfold.lab`, version **0.7.3-beta34** (code 48). Model weights are unchanged.

### What’s new

- Harness-style MCP config: stdio `command`/`args` (`python local_mcp.py`) or HTTP `url`. Legacy `local://python` still opens the built-in server.
- Per-tool approval card with **Deny**, **Allow once**, and **Always allow**. Background notification uses the same three actions. A tap inside the 500 ms permission-prompt cooldown opens the same card again as a confirm.
- Card, notification, and confirm share one renderer. Tool names, server labels, and arguments are sanitized for display.
- When MCP is enabled, the system prompt uses an open-ended addendum: the built-in phone catalog is not exhaustive.

### In app

1. Cold start after bootstrap: toast **MCP bootstrap: enabled get_current_time**.
2. **+ New** → ask for UTC time via `mcp_remote` → **Allow once** or **Always allow**.
3. If the first tap is immediate, confirm on the second card.

### Host MCP verification

```sh
export ADBMCP_ALLOWED_DEVICES=<device-serial>
sh ~/workspace/code-bootstraps-llama.cpp-v1.0.0/scripts/mcp-stack-verify.sh
```

See [BETA-CHRISTMAS.md](BETA-CHRISTMAS.md) and [BETA33.md](BETA33.md).
