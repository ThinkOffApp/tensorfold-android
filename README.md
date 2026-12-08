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

Qwen4 CPU chat only; Java UI, streaming text, stop and new-chat controls. Android voice is pending. The bridge currently starts a generation through `tf_chat_generate_messages`; it does not yet expose the persistent load/reset/config contract of the iPhone app.

Fold8 diagnostic CPU measurements ranged roughly 0.7–1.1 tokens/s under different cache and context conditions. These are engineering measurements, not a release benchmark. A 48-step serial/four-worker read comparison matched all BF16 logits exactly but showed no speed gain under that run’s memory pressure; the complete Android self-reference suite is still pending. Matching Apple token outputs is not an Android acceptance requirement; repeatability uses the Android engine's own fixed model and settings.

Measurements and model setup belong in the recipes repository once approved; this app will pin that recipe rather than duplicate its settings. No public Android recipe or release is approved yet. No weights, signing keys, device identifiers or signing configuration belong here.
