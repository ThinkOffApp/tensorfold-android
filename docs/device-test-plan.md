# Parallel device testing

Run the S26+ and A57 work at the same time. The Note9 connects to Miryam by USB. Each device has its own queue, logs and stop conditions. See [release tracker #6](https://github.com/brianreborn/tensorfold-android/issues/6).

## First round results

- **S26+** — The changed engine required GPU validation. After the app completed validation, an identical APK reinstall preserved it. Connect returned the exact requested word in 8.36 seconds. A Java-only change still needs its own trial.
- **A57s** — See [the follow-up](a57-validation.md#follow-up-with-both-displays-awake). Leave the second phone out of load tests until the system failure is understood.
- **Note9** — Both APKs installed via Miryam. The SM-N960U opened the app in 910 ms and passed the primary controls and model picker tests. A native query on the Adreno 630 reported Vulkan 1.1.183, no 16-bit storage-buffer access and no subgroup shuffle support. Current LFM3 shaders require both. No weights were transferred. See [#20](https://github.com/brianreborn/tensorfold-android/issues/20).

## First round assignments

| Platform | Start with | Advance when |
| --- | --- | --- |
| S26+ | Cold Qwen4 Connect completion and compatible reinstall | A real completion succeeds without opening chat first |
| First A57 | LFM3-1.7B on the pinned build | GPU check, short answer and a repeat after restart agree |
| Second A57 | MiniCPM5-2B on the experimental build | A candidate reproduces correct answers and executable code |
| Note9 via Miryam | USB inventory, installation and Vulkan capability check | LFM3-1.7B can load safely and answer a short prompt |

## S26+ coding

1. Keep a stable APK and engine pin while the A57s try native changes. Exercise both Qwen4 variants separately. Record the first completion after a cold start, a Java-only reinstall and a changed runtime. Capture HTTP status and time to first token. See [#14](https://github.com/brianreborn/tensorfold-android/issues/14).
2. Replay [#17](https://github.com/brianreborn/tensorfold-android/issues/17) in local chat. Verify adjacent discovery calls, a denied second lookup, cancellation, restored history and recovery with thinking off. Check single-call Connect separately. Reproduce pending approval before trusting the harness diagnosis.
3. Run the [Hermes fixtures](qwen4-validation.md) at High and XHigh. Grade the files after each repair. Repeat a matched repair in the app with NewTermux. Increase context pressure only after a short repair works. A failed endpoint pauses dependent runs on this device.

## A57 correctness and performance

Use the [previous results](a57-validation.md) as the baseline. Match weights, prompt IDs, generation limits, power state and thermal conditions. Record actual submission and fence errors. Compare the pinned engine with the experimental binary at its unchanged default first.

1. On the second phone, try four layers per submission, then one, two and eight. Compare unrestricted submission and the per-dispatch diagnostic separately. Test the Finland prompt before the [graded Python prompt](https://github.com/brianreborn/tensorfold-android/issues/18). Stop the current configuration on corrupt output or a runtime failure.
2. Repeat promising settings across cold and warm runs. Swap the two small models between phones to distinguish device effects from model effects. Confirm the selected candidate in the installed app on both phones. Compare speed only for correct outputs.
3. Investigate [15B latency](https://github.com/brianreborn/tensorfold-android/issues/19) through bounded profiling after reviewing the prior restart. Keep it outside the repeating suite.

## Note9 compatibility

Follow [#20](https://github.com/brianreborn/tensorfold-android/issues/20) on Miryam using the authorized USB serial. Check API 28 or later and arm64-v8a, then installation, launch, Vulkan initialization, memory and storage, and finally LFM3-1.7B generation. Preserve existing installations and models. Record the first failed stage. A short reply and follow-up are enough for this trial.

## Coordination

Build once per candidate and stage immutable copies before starting parallel runs. Use a separate native output directory for experimental builds. Record host, serial, app and engine revisions, APK and library hashes, model identity and run directory. Serialize work on each phone. Keep ADB forwards distinct and avoid overlapping accessibility sessions. Dim and keep displays awake for UI tests, restore settings afterward and use accessibility logs without screenshots.

Leave GPU checks enabled. Stop a device on crash, restart, unsafe heat or lost control. Continue independent work elsewhere. Before promoting a shared engine change, retest the S26+ baseline and the affected small models. Keep compatibility results separate from the Qwen4 release decision.
