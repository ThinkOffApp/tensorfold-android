# 16k session profile (S26 lab experiment)

`EngineSetup.MAX_CTX` raised from **4096** to **16384**; `PROMPT_CAP` from **1792** to **8192**. The engine still exposes `TF_VK_MAX_CTX`; hard prefill cap is **session − 256** tokens ( **16128** at 16k).

## App-side budgets (typical chat, 768 reply tokens)

| | 4k (Beta 35 ship) | 16k (this experiment) |
|--|-------------------|------------------------|
| Session | 4096 | 16384 |
| `promptBudget(768)` | ~1728 | ~8152 |
| MCP `lab_tools` + history planning | tight | much larger |

**Risk:** KV and activation memory scale with session length. At 4096, S26 PSS was already ~5.4 GB with Qwen4; 16k may OOM or slow prefill — measure before shipping.

## Reproduce on device

```sh
ADB="-s 192.168.4.26:37035"
PKG=com.thinkoff.tensorfold.lab
adb $ADB install -r app/build/outputs/apk/github/debug/app-github-debug.apk
adb $ADB shell dumpsys meminfo $PKG | sed -n '1,25p'
# Open chat, Qwen4 loaded, send one short question with MCP on, then:
adb $ADB shell dumpsys meminfo $PKG | sed -n '1,25p'
adb $ADB logcat -d -s TensorFold | tail -20
```

Look for `prompt:` lines in logcat and **TOTAL PSS** in `dumpsys meminfo`. Engine stderr (`run-as` `cache/engine-stderr.log`) should **not** show `PromptTooLong` on a new chat with full MCP suite.

## S26 snapshot (2026-12-25, githubDebug after install)

| Phase | TOTAL PSS |
|-------|-----------|
| App open, model not yet loaded | ~78 MB |
| After prior 4k sessions (logcat) | GPU check + reply ~386 tok at 6.7 tok/s |

MCP suite probe (`MCP_SUITE_PROBE`) still reports all six servers OK. **Full 16k Qwen4 prefill PSS** needs one new chat turn after this build; compare `dumpsys meminfo` before/after first reply and watch for OOM in `engine-stderr.log`.

## Rollback

Set `MAX_CTX = 4096` and `PROMPT_CAP = 1792` in `EngineSetup.java` and reinstall.