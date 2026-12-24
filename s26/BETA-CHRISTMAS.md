# Christmas beta (0.7.3-beta32) · fork vs ThinkOffApp 0.7.3

**ThinkOffApp [v0.7.3](https://github.com/ThinkOffApp/tensorfold-android/releases/tag/v0.7.3)** is the upstream Christmas preview: bridges, voice, app launcher — **without** the S26 inference-lab stack (`LiveAnswer`, `WorkLab`, Beta 28–31 diagnostics).

This fork keeps upstream 0.7.3 product features and adds:

- **Callo quick answers** and **LiveAnswer** routing (turn off quick answers for stock / upstream-style agent chat).
- **Beta 31 lab** with three explicit arms: stock (arm 0), Callo+stops (arm 1), fork optimized (arm 2).
- **On-device MCP** (`local://python` / Chaquopy) on `githubDebug` with `mcp-bootstrap.json`.
- **Performance charts** in the lab ZIP and **Settings → Diagnostics → Open performance charts**.

## Measure

1. Install **githubDebug** or signed S26 build with Qwen4 present.
2. **Settings → About → Advanced → Diagnostics → Do the test** (Beta 31, ~75 min on S26+).
3. Share **Profile ZIP** or tap **Open performance charts**.
4. On a host:  
   `python3.11 s26/tools/work28.py LF-beta31-profile.zip`  
   `python3.11 s26/tools/charts31.py LF-beta31-profile.zip -o beta31-charts.html`

**Stock** in charts = lab arm 0 = full agent, same as upstream 0.7.3 chat with **Callo quick answers** off.  
**Optimized** = arm 2 = hybrid shell parser + compact HumanEval policy.

## MCP checklist (before release e2e)

On host (device on wireless adb):

```sh
export ADBMCP_ALLOWED_DEVICES=192.168.4.26:36231   # your serial
sh ~/workspace/code-bootstraps-llama.cpp-v1.0.0/scripts/tensorfold-phone-mcp-bootstrap.sh --enable-tool get_current_time
sh ~/workspace/code-bootstraps-llama.cpp-v1.0.0/scripts/tensorfold-phone-mcp-e2e.sh
```

In app: **+ New chat** → ask “What time is it?” → approve tool if prompted → numeric/time answer without full-agent ramble.

Lab **SESSION30** (four MCP repair thresholds) must pass inside Beta 31; profile ZIP confirms `tests=2 failed=0` on all sessions.

## Release gate (single phone run)

| Gate | Target |
|------|--------|
| Structural | `Structural failures: 0`, 17/17 PASS |
| Short answers | speed ≥50%, accuracy ≥46/48, coverage ≥44/48 direct |
| MCP sessions | 4/4 at agent, 75, 80, 85, 90 |
| HMX | `LAB_CHUNK hmx=1`, no `VK_HMX_FALLBACK_GPU` |
| MCP bootstrap | `local://python` tool enabled after cold start |

## References

- [BETA31.md](BETA31.md) · agent chat / maintenance
- [BETA28.md](BETA28.md) · coding workload arms
- `docs/chat-tools-framework.md` · MCP vs built-in tools
- `docs/local-dev-mcp.md` · host bootstrap