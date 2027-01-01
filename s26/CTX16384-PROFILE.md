# 64k session profile (S26 lab experiment)

`EngineSetup.MAX_CTX` is **65536**, `PROMPT_CAP` is **49152**, and chat/Connect replies default to **16384**. Java budgets at most 48896 prompt tokens with the full reply reserve and a 256-token template margin. Native `TF_VK_MAX_CTX`, reply validation, and prefix token tracking support 65536. This source profile still needs an Android build and device runtime validation.

## App-side budgets (16k reply reserve)

| | 4k (old profile) | 16k (intermediate profile) | 64k (current source) |
|--|-------------------|------------------------|
| Session | 4096 | 16384 | 65536 |
| Prompt cap | 1792 | 8192 | 49152 |
| `promptBudget(16384)` | ~1728 | ~8152 | 48896 |
| MCP prompt schemas | Full fitted list | Full fitted list | Two discovery tools, then lazy results |

**Memory estimate:** Qwen4’s sparse-attention KV allocation grows by roughly 1.03 GiB from 16k to 64k, before transient prefill buffers. Auto expert caching is unchanged by default. Memory Saver reduces the automatic expert budget by 1024 MiB, floored at 512 MiB; an explicit cache value overrides it. Measure PSS and prefill on each target device before shipping.

**History fitting:** `ChatContext.keepFrom` keeps complete recent turns, targets 60% of the prompt budget to avoid sliding one turn per request, and preserves the system message. It does not summarize. ConnectServer trims whole turns through `ChatContext.fit`. Keep these policies unchanged as context grows.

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

## Historical 4k snapshot (2026-12-24, githubDebug)

| Phase | TOTAL PSS |
|-------|-----------|
| App open, model not yet loaded | ~78 MB |
| Engine ready | `max_ctx=4096` |
| Tool listing failure | `PromptTooLong` with 59 schemas fitted (about 7864 estimated tokens reserved) |

That APK was assembled with `--skip-native`, so it retained the old 4k native library and the engine also capped `TF_VK_MAX_CTX` at 4096. The historical full-schema prompt failed with `PromptTooLong`; lazy discovery now removes that catalog cost from initial prefill. The current checkout still needs a native build and 64k device profile; do not treat a `--skip-native` install as a 64k test.

After building from the pinned engine checkout, install the APK and confirm `VK_ENGINE_READY ... max_ctx=65536` in `engine-stderr.log` before measuring memory or tool discovery. Exercise a long coding request through both chat and ConnectServer, check a 16k reply budget, and inspect PSS/prefill latency.

## Rollback

Set `MAX_CTX = 4096` and `PROMPT_CAP = 1792` in `EngineSetup.java` and reinstall.
