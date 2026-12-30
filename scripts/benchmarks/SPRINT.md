# Angel phone sprint

Use the installed lab app with Server mode enabled and the chosen weights downloaded and GPU checked. Keep keys private. To enable Server mode on a debug install with ADB, run the following from this directory. This restarts the app if Server mode was off. Choose a new key file path.

    python3 enable-lab-server.py SERIAL ~/phone.key

On Angel, configure both A57s with Python 3 and PyYAML. This checks the authenticated model IDs, backs up the profile and adds aliases to the active Hermes home. The default model stays selected. In Hermes use `/model lfm3-coder` for galaxy1 or `/model minicpm5-coder` for galaxy2. These are endpoint aliases for the installed models. Only Qwen4 has a separate Coder profile.

    python3 hermes-phones.py /tmp/a57-benchmark-key ~/.hermes/galaxy2.key

Start one S26+ session on Angel. Screen runs in the foreground detached from its display. Use another terminal to attach. The grader needs SSH access to miryam with the rootless Podman image already present. Install Pygments for syntax highlighting.

    ANDROID_SERIAL=192.168.4.26:42153 S26_KEY_FILE=/tmp/qwen-benchmark-key HUMANEVAL_DATA=/tmp/emmanuel-humaneval.jsonl.gz sh sprint.sh
    screen -x localfrontier-benchmark

Use Ctrl-A then 0 for prompts and grades, 1 for Connect and engine logs, 2 for battery and CPU, 3 for results. Ctrl-A then d detaches. After completion use `screen -S localfrontier-benchmark -X quit` before another run. Keep the printed private directory for requests, answers, grading logs and results. The five selected cases are a smoke sample. Exit zero means grading finished, even if a solution failed.

## Phone reasoning and model names

Run `python3 angel-reasoning.py` on Angel with system Python and PyYAML after configuring the phones. This patches the installed Hermes d8778557 main and auxiliary request builders and backs up changed files in the printed directory. Restart Hermes to load changes. Recheck the adapter after Hermes upgrades. The pinned engine passes Qwen low and xhigh to its template. Gradle strips the library again during packaging. Verify the source hash against engine-pin.json and the installed hash against the APK entry.

| Hermes aliases | Phone model | Sprint defaults |
|---|---|---|
| lfm3-chat, lfm3-coder | [LiquidAI LFM3-1.7B](https://huggingface.co/LiquidAI/LFM3-1.7B/tree/f382538cba9c99c6706a608e91c567c7b530b751) | enable_thinking false |
| minicpm5-chat, minicpm5-coder | [ThinkOff MiniCPM5-15B-A2.5B NVFP4](https://huggingface.co/ThinkOff/MiniCPM5-15B-A2.5B-NVFP4-experts/tree/957bde59a6bcebacba1c597597d8c6dffd5dc9d1) | enable_thinking false |
| qwen4-chat, qwen4-coder | [SC117 v3.5 NVFP4](https://huggingface.co/BrianReborn/Qwen4-35B-A3B-SC117-abliterated-v3.5-NVFP4/tree/48401d94fab0e7721fb0c854fd027b2465858ff0) | high for chat, low for coder |

The A57 aliases share each phone's chat profile. Their templates default to thinking on. The sprint opts out to conserve output tokens. Liquid AI cautions that disabling traces may be inconsistent. [OpenBMB](https://huggingface.co/openbmb/MiniCPM5-15B-A2.5B) also documents a boolean switch. [Qwen4](https://huggingface.co/Qwen/Qwen4-35B-A3B) supports off, low, high and xhigh. Hermes none maps to off.

After HumanEval exits, run `sh next-terminal.sh` to add Terminal-Bench and Harbor windows to the existing benchmark session. The prepared sampler uses a threefold agent timeout. Check the verifier result separately from process exit.

The adapter keeps distinct A57 names in Hermes, translates them at the HTTP boundary, and adds a compact coding instruction to Coder tool requests. Hermes can issue multiple tool calls. LocalFrontier queues model generations.

To check one route in the benchmark session, run the following from the repository root. The probe prints channel lengths and tool-call counts without displaying model output.

    screen -S localfrontier-benchmark -X screen -t wire sh "$PWD/scripts/benchmarks/wire.sh" lfm3-coder

An optional second argument points to a Terminal-Bench launcher directory. The probe waits for its exit record before using the same phone.

To run the complete HumanEval dataset after the current Terminal-Bench trial, start `s26-full-sprint.sh` in the benchmark Screen session. It verifies the source library against the engine pin and the installed library against the APK, retries case 132 at xhigh, then runs all 164 cases with thinking off. Each run records its configuration and individual results under `~/localfrontier-benchmarks`. Reuse the same `--run-dir` to resume after an infrastructure failure. Pass `S26_SKIP_WAIT=1 S26_SKIP_INSTALL=1` only when the previous trial has ended and the APK is already installed.

After the full run, `record-humaneval.py` produces a Markdown report and a sanitized JSON ledger in `docs/benchmarks`. Supply the APK, installed native library, and pre-packaging source library SHA-256 values printed by the sprint; use `--watch` to wait for all 164 terminal outcomes. It refuses to score an incomplete run or one whose latest result includes an infrastructure or grader error. Keep raw requests, generated code and grading logs in the private run directory.

For the S26+ Coder profile's current reasoning and reply defaults, run `bash scripts/benchmarks/s26-coder-default-humaneval.sh` inside `screen -S localfrontier-benchmark`. It verifies the installed build, captures the advertised profile and selected settings, omits request-level effort and reply overrides, and refuses an advertised reasoning-off default. It runs all 164 tasks, records a sanitized report, and regrades with the pinned official evaluator. The phone's settings determine the actual effort and limits; capture them anew for each run. The script uses a two-hour host timeout per request and keeps raw outputs private.

Run `minicpm-diagnose.sh` inside the benchmark Screen session to save optional and required tool-call requests and responses under a private temporary directory. Its output may contain model-generated text.
