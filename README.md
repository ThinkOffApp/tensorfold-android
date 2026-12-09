# TensorFold Android app (private staging)

Android chat UI and JNI bridge over the TensorFold C ABI. Engine implementation and model weights are external. No Qualcomm SDK content is included.

## Build

Use JDK 17+, Android SDK 36, NDK 27.2 and Zig 0.17.0. Set `ANDROID_HOME`, `ANDROID_NDK_HOME`, `ZIG`, and `TENSORFOLD_ENGINE_DIR`, then run:

```sh
sh scripts/build-native.sh
./gradlew assembleDebug
```

The engine base and local adapter hashes are recorded in `engine-pin.json`. The adapter is still a private overlay: the base commit alone does **not** contain the Android C ABI. Supply the reviewed overlay checkout until the engine port is upstream. Generated libraries and local SDK paths are ignored by Git.

## Current scope and validation

Qwen4 chat with the packaged native engine; Java UI, streaming text, stop and new-chat controls. The bridge currently starts a generation through `tf_chat_generate_messages`; it does not yet expose the persistent load/reset/config contract of the iPhone app.

## Voice preview

Tap **Voice on** and grant microphone access to start a foreground hands-free conversation: listen, generate the answer, speak it, then listen again. **Voice off**, **Stop**, **New chat**, or leaving the app pauses the loop. Listening is disabled during generation and speech output to avoid feeding the app its own reply. Three consecutive silence/no-match errors pause listening; tap Voice to retry.

Voice requires Android 12+ with an available **on-device** recognition service and an installed offline TTS voice matching the device language. It does not fall back to network recognition or a network-required TTS voice. The OS may need its language assets installed separately; unavailable services/languages leave text chat usable. Speech output starts at a clause boundary or after six complete words, then continues in chunks as tokens arrive. The microphone stays closed until generation and all queued speech finish. **Voice / system settings** saves a shared system instruction and an end-of-turn silence request (default 1.5 seconds, range 0.5–5); the Android recognizer may override the silence hint. Saving settings starts a new chat. No background microphone, wake word, or spoken interruption is implemented.

Build and host checks:

```sh
./gradlew assembleDebug lintDebug
sh scripts/test-voice-text.sh
```

These are build/static/text checks, not a phone speech test. Before release, the device owner must check microphone denial/grant, offline recognition, TTS availability, Stop during speech, app background/resume, and several alternating spoken turns. No phone installation is implied by these checks.

Fold8 diagnostic CPU measurements ranged roughly 0.7–1.1 tokens/s under different cache and context conditions. These are engineering measurements, not a release benchmark. A 48-step serial/four-worker read comparison matched all BF16 logits exactly but showed no speed gain under that run’s memory pressure; the complete Android self-reference suite is still pending. Matching Apple token outputs is not an Android acceptance requirement; repeatability uses the Android engine's own fixed model and settings.

Measurements and model setup belong in the recipes repository once approved; this app will pin that recipe rather than duplicate its settings. No public Android recipe or release is approved yet. No weights, signing keys, device identifiers or signing configuration belong here.
