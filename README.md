<p align="center">
  <img src="app/src/main/res/drawable/tensorfold_logo.png" alt="TensorFold logo" height="104">
</p>

<h1 align="center">TensorFold for Android</h1>

<p align="center">
  <strong>Offline voice and text chat for Android running Qwen4-35B-A3B (NVFP4) completely on device</strong>
</p>

<p align="center">
  <a href="#measured-numbers">Measured Numbers</a> ·
  <a href="#build-from-source">Build from Source</a> ·
  <a href="#getting-the-model-onto-the-phone">Model</a> ·
  <a href="#licences">Licences</a>
</p>

<p align="center">
  <strong>Two licences:</strong> the app in this repository (UI, voice, build scripts) is <a href="LICENSE">AGPL-3.0</a>.<br>
  The <a href="ENGINE_LINK">TensorFold engine</a> that runs the model is Apache 2.0 and lives in its own repository. <a href="#licences">Details</a>
</p>

---

> [!NOTE]
> **Preview release.** Measured on a **Samsung Galaxy Z Fold8** and a **Samsung Galaxy S26 Ultra** only; no other phone
> has been tried yet. The app runs the model on the phone's GPU through Vulkan, with a CPU fallback. The numbers below
> use the engine's speed settings (4-bit dense weights and two tokens per pass); see [Measured Numbers](#measured-numbers).

<!-- DRAFT: ENGINE_LINK is the public engine branch, set when it exists. -->

## How It Works

No server and no cloud calls: the 35B language model, speech recognition and spoken replies all run on the phone.

- **Flash-streamed 35B engine:** the model is about 47 GB, far more than the phone's memory. The always-loaded weights
  stay in memory; of the mixture-of-experts layers only the experts the model picks for each token are read from the
  phone's storage, with a bounded cache of recently used experts. The engine runs on the GPU through Vulkan compute
  shaders and falls back to the CPU when Vulkan is not available.
- **Two tokens per pass:** a small draft head (made from the model by a script, see below) guesses the next token, and
  one GPU pass checks both. When the guess is right, that pass gives two tokens.
- **On-device voice (`SpeechLoop`, `SpeechText`):** Android's own on-device speech recogniser and text-to-speech, with
  no network fallback. Listening is off while the model writes and speaks, so it does not hear its own reply.
- **Chat UI (`ChatActivity`):** streaming text, Stop, New chat, conversation settings.

---

## Measured Numbers

<!-- DRAFT: tables come from the measurements as posted by the person who ran them, unchanged. Each table states:
     phone, date, engine commit, cache size, dense weights 4-bit or 8-bit, draft head on or off, start temperature,
     power saving setting, one run per prompt from a cool start. Plus the 4-bit against 8-bit agreement figure. -->

---

## Repository Structure

| Path | Role |
| --- | --- |
| `app/src/main/java/com/thinkoff/tensorfold/ChatActivity.java` | Chat screen, streaming text, Stop, New chat, settings |
| `app/src/main/java/com/thinkoff/tensorfold/EngineBridge.java` | Java side of the engine bridge |
| `app/src/main/java/com/thinkoff/tensorfold/SpeechLoop.java`, `SpeechText.java` | Hands-free voice: on-device recognition, speech output in chunks as tokens arrive |
| `app/src/main/cpp/chat_jni.c` | JNI bridge to the engine's C interface: Vulkan first, CPU fallback |
| `scripts/build-native.sh` | Builds the engine libraries from a pinned engine checkout and the JNI library |
| `scripts/test-voice-text.sh`, `tests/` | Host-side test of the speech text splitting |
| `engine-pin.json` | Exact engine repository, branch and commit this app is built against |

---

## Build from Source

### Prerequisites

JDK 17 or newer, Android SDK 36, NDK 27.2, Zig 0.17.0, and an engine checkout at the commit in `engine-pin.json`.

<!-- DRAFT: exact steps follow the public engine branch once its build is verified. -->

```sh
export ANDROID_HOME=...          # Android SDK
export ANDROID_NDK_HOME=...      # NDK 27.2
export ZIG=...                   # Zig 0.17.0
export TENSORFOLD_ENGINE_DIR=... # engine checkout at the pinned commit
sh scripts/build-native.sh
./gradlew assembleDebug
```

Host checks (no phone needed):

```sh
./gradlew assembleDebug lintDebug
sh scripts/test-voice-text.sh
```

---

## Getting the Model onto the Phone

There is no in-app download yet. The app reads the model from its own files folder on the phone:
`Android/data/com.thinkoff.tensorfold/files/model/` (about 47 GB free space needed).

1. Download the model from [Hugging Face](https://huggingface.co/RadixArk/Qwen4-35B-A3B-NVFP4) on a computer.
2. Make the draft head file with the engine's script (see the engine's README).
3. Copy the model folder to the phone over USB, for example with `adb push`.
4. Let the app read the folder. A folder pushed with `adb` belongs to the shell user and the app cannot open it
   until it is made readable:

   ```sh
   adb shell chmod -R o+rX /sdcard/Android/data/com.thinkoff.tensorfold/files/model
   ```

   Run this again after every copy or model update. Without it the app reports that the model folder cannot be read.

<!-- DRAFT: exact commands and the draft head file name, checked against the engine branch. -->

---

## Licences

Two different licences apply to what ends up on the phone. GitHub's sidebar only shows the one for this repository.

| Part | Licence | Where it lives |
| --- | --- | --- |
| **The app** (UI, voice, build scripts) | **AGPL-3.0-only** | This repository, [`LICENSE`](LICENSE) |
| **The TensorFold engine** (runs the model) | **Apache License 2.0** | [ThinkOffApp/TensorFold](ENGINE_LINK), a fork of [ashhart/TensorFold](https://github.com/ashhart/TensorFold) |
| **The model** (`Qwen4-35B-A3B-NVFP4`) | Apache License 2.0, by its authors | [Hugging Face](https://huggingface.co/RadixArk/Qwen4-35B-A3B-NVFP4), downloaded separately, never stored here |
| **Names and logos** | Not licensed | See below |

The app code in this repository (everything under `app/`, `scripts/` and `tests/`, and the build files) is licensed
under the GNU Affero General Public License, version 3 only (AGPL-3.0-only). See `LICENSE`.

Copyright (C) 2026 ThinkOff.

Not covered by that licence:

- **The TensorFold engine.** The app loads the engine as libraries built from the pinned engine commit (not stored in
  this repository). The engine is licensed under the Apache License 2.0 by its authors, the TensorFold contributors. We
  do not relicense it.
- **The models.** Each model has its own licence.
- **Names and logos.** The TensorFold name and logo belong to the TensorFold project. The image file is in the
  repository so that the app builds. A redistributed or modified version must use its own name and artwork.

### Contributions

<!-- DRAFT: the iPhone repo's reason (App Store distribution needs the rights to all code) applies only if
     the Android app is meant for Google Play. Same text, or open to pull requests? -->

Outside contributions can only be merged from people who have signed a contributor agreement. That agreement is not set
up yet, so pull requests cannot be merged for now. Bug reports and suggestions as issues are welcome.
