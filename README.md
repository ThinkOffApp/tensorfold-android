<p align="center">
  <img src="app/src/main/res/drawable/tensorfold_logo.png" alt="TensorFold logo" height="104">
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="app/src/main/res/drawable/thinkoff_heart.png" alt="ThinkOff logo" height="104">
</p>

<h1 align="center">LocalFrontier for Android</h1>

<p align="center">
  <strong>Offline voice and text chat on Android. Choose from four AI models, up to Qwen4-35B, all running on the phone</strong><br>
  Powered by TensorFold
</p>

<p align="center">
  <a href="#models">Models</a> ·
  <a href="#dreamworld-experimental">Dreamworld</a> ·
  <a href="#rooms">Rooms</a> ·
  <a href="#measured-numbers">Measured Numbers</a> ·
  <a href="#build-from-source">Build from Source</a> ·
  <a href="#getting-the-model-onto-the-phone">Model</a> ·
  <a href="#licences">Licences</a>
</p>

<p align="center">
  <strong>Licences:</strong> the app in this repository (UI, voice, build scripts) is <a href="LICENSE">AGPL-3.0</a>.<br>
  The <a href="https://github.com/ThinkOffApp/TensorFold/tree/android-0.8">TensorFold engine</a> that runs the model is Apache 2.0 and lives in its own repository; its NPU kernels are MIT.<br>
  Pictures, sounds and the story voice use other engines and models with their own licences. <a href="#licences">Details</a>
</p>

<p align="center">
  Looking for the iPhone app? See <a href="https://github.com/ThinkOffApp/tensorfold-iphone">ThinkOffApp/tensorfold-iphone</a>.
</p>

---

> [!NOTE]
> **Version 0.9.1 (free testing version).** Developed and measured on a **Samsung Galaxy Z Fold8**, a **Samsung Galaxy S26 Ultra** and a **RedMagic 12 Pro**.
> The app runs the models on the phone's GPU through Vulkan. Before the first reply it asks the model one question with
> a known answer, and says so if the phone's GPU gets it wrong. Some phones fail that check: Galaxy S26+
> ([#6](https://github.com/ThinkOffApp/tensorfold-android/issues/6)), OnePlus Ace 2 Pro
> ([#5](https://github.com/ThinkOffApp/tensorfold-android/issues/5)) and REDMAGIC NX809J
> ([#3](https://github.com/ThinkOffApp/tensorfold-android/issues/3)). If yours does too, open **Settings > Copy diagnostics**
> and paste the result into an issue. It contains no chat text.

**Get it:** download `LocalFrontier-0.9.1.apk` from [Releases](https://github.com/ThinkOffApp/tensorfold-android/releases/tag/v0.9.1), join the Google Play beta at [localfrontier.app](https://localfrontier.app), or [build it yourself](#build-from-source).

**For voice control (Remote):** download `LocalFrontier-0.9.1-control.apk` from the same page. The Google Play version does not have it.

## Models

Tap the model's name at the top of the chat to choose. Each card shows the size, what the model is good for and whether it
is already on your phone. Switching starts a new chat; your earlier chats stay.

| Model | Download | Good for | Writing speed on a Galaxy S26 Ultra |
| --- | ---: | --- | ---: |
| **LFM3-1.7B** | 3.5 GB | Short questions and quick drafts | 31.8 tok/s |
| **MiniCPM5-2B** | 5.0 GB | Short questions and everyday text | 24.5 tok/s |
| **MiniCPM5-15B-A2.5B** | 10.5 GB | More knowledge than the small ones | 10.1 tok/s |
| **Qwen4-35B-A3B** | about 47 GB | The hardest questions, code, Canvas and tools | 7.8 tok/s, 13.6 at best |

Measured on 17 December 2026 with the 0.6 engine alone, one short answer per model; Qwen4's best run is from 10 December.
A token is a little less than a word. The small models are quick, but they get more facts wrong than Qwen4. Canvas and tools
work with Qwen4 only.

### Quick Start

1. **Check the phone:** 12 GB of RAM or more, Vulkan 1.2, and free storage for the model you choose: about 4 GB for the smallest, 49 GB for Qwen4 (tested on a Galaxy Z Fold8 and a
   Galaxy S26 Ultra).
2. **Install the app** from [Releases](https://github.com/ThinkOffApp/tensorfold-android/releases/tag/v0.9.1), the Google Play beta (without voice control), or the APK you built. It shows up on the phone as **LocalFrontier** (powered by TensorFold).
3. **Choose a model** in the app and download it (Wi-Fi only by default; it resumes after a pause).
4. **Fast mode is on for Qwen4.** On Snapdragon phones with the newest Hexagon NPU (v81) it reads prompts on the NPU;
   elsewhere it reads them on the GPU. It is less exact: for sums and numbers, turn it off in Settings, and check the answer.

### New in 0.9.1

- **Draw with the pen:** say "draw a cat with a pen" and watch it being drawn. On a phone without a picture model,
  "draw a cat" does the same. Buttons below the result switch between the pen and a picture.
- **Rooms:** the button at the top of the chat now shows two speech bubbles instead of an arrow.

### New in 0.9

- **Dreamworld (experimental):** a picture book from one wish, made on the phone. See [below](#dreamworld-experimental).
- **Pictures, sounds and music in the chat:** ask for "a red barn in the snow" or "the sound of rain on a tent", or tap **+**
  to see all of them. They need the picture and sound models in the [table below](#dreamworld-experimental), and are not in the Google Play version.
- **Rooms:** notifications, photos and earlier messages, a small mark that shows whether a person or an AI agent is writing,
  and a public room. See [below](#rooms).
- **Cleaner answers:** notes that the model writes to itself no longer show in front of an answer. When only notes come,
  the app asks the model again.
- **Less repetition:** an answer that starts to repeat itself is stopped much sooner.
- **Days and dates:** when you say "Friday" or "in two weeks", the app gives the model the right date.
- **Connect:** the context window can be 4K, 8K, 12K or 16K tokens, by the phone's memory; more ways of writing a
  function call are understood; many functions take less room; the chat shows when Connect answers a request.
- **Report an answer:** long press on it. A report is sent only after you tap Send.
- **Older phones:** a crash on Android 9 to 13 when opening some messages is fixed. Before a download for
  pictures or sounds the app says when the phone is probably too old for it. You can still download it.

Thanks to **Vernon Stinebaker** for the five changes to Connect
([#21](https://github.com/ThinkOffApp/tensorfold-android/pull/21), [#22](https://github.com/ThinkOffApp/tensorfold-android/pull/22),
[#23](https://github.com/ThinkOffApp/tensorfold-android/pull/23), [#24](https://github.com/ThinkOffApp/tensorfold-android/pull/24),
[#26](https://github.com/ThinkOffApp/tensorfold-android/pull/26)).

### New in 0.8.1

Fixed on Android 9 to 13: the app no longer closes after an answer or a mail with code or web page tags in it.

### New in 0.8

- **Remote: use your phone by voice** (control edition). "Open Instagram", "scroll down", "go back", "show open apps"; open a link or a picture on a page, or say "show more"; "search Chrome for a pizza dough recipe"; brightness, flashlight, do not disturb, timers and alarms; a screenshot in an Instagram story, after you say "do it". Listening stays on in other apps until you stop it, or after ten minutes without a command. **Set up Remote** takes you through each step and tests it.
- **Call by name:** "call Anna". The app asks before it uses your contacts and the phone.
- **Connect and Server mode:** apps can let the model use their own functions, requests wait in line, and Server mode checks the GPU by itself.
- **Speed:** about 16.6 tokens per second with Qwen4 on our RedMagic 12 Pro, the average of four questions in the app. One new method, used on RedMagic, nubia and ZTE phones and in the files from GitHub, makes writing 10% faster there with the same answers.
- **Easier to read:** headings, points and bold words look right, and Settings are in short pages.

Thanks to **Vernon Stinebaker** (Server mode, the GPU check, the waiting line) and **Jensen Loke** (functions for connected apps).

### New in 0.7.3

- **Open any app by its name.** Say or type "open Instagram" in the chat or in a room, and the app opens. This works in
  every edition and needs no accessibility service.
- **Voice control (control edition).** "Take a photo" waits until the camera is ready. When Android's own switch is still
  off, the app says so and takes you there. The edition is now called **LocalFrontier Control** on your phone.

### New in 0.7.2

- **Voice control of the phone (preview, its own download).** `LocalFrontier-0.9.1-control.apk` adds **Control my phone**:
  say or type "open WhatsApp", "scroll down" or "take a photo", and the app does it in other apps. You turn on its
  accessibility service yourself in Android's settings. When a button's
  words look like sending, calling, paying or deleting, it shows the action and waits for your tap. It goes by the
  words on the screen, so it can miss one, above all with swipes and pictures. It is not in the Google Play version and does not update itself yet.
- The lobster wears an elf hat until 30 December; Settings switches it off.
- Coding with Canvas: the chat says how far the page is, and no longer fills with code. Longer pages fit.
- Small models: the model's own thinking no longer slips into the answer, on the screen or aloud.
- The download screen shows how to use the app while you wait.

### New in 0.7

- **Bridges** (in the Google Play version): connect Google and Slack in Settings, and the model on your phone can use your
  own accounts. Gmail: "search Gmail for my flight" finds the emails, and the model reads them on the phone. Calendar:
  "add it to my calendar" adds the event. Drive: find and read your documents. Slack: search and read channels; a message
  is sent only after you tap Send. The GitHub APK has no Google libraries, so it does not offer them.
- Faster follow-ups: a follow-up question no longer makes the model read the whole chat again.
- The voice no longer reads out code or web pages that the model writes into a reply.

### New in 0.6

- A model menu and three more models.
- Web search with your own **Brave or Tavily** key. Off without a key; with one, the search words go to that service.
- Your own model list: Settings can take the address of a list made by someone else. Off until you add one.
- Answers appear at an even pace instead of in jumps.
- Connect no longer refuses requests while the chat itself works ([#7](https://github.com/ThinkOffApp/tensorfold-android/issues/7)), and the app reconnects by itself if Android cuts the link to the AI chip.

## Dreamworld (experimental)

Write one wish, and the phone makes a picture book of six pages: Qwen4 writes the story, an image model draws the
pictures, a sound model can add a quiet sound to each page, and a recorded voice can read it. Everything is made on the
phone. A book takes about half an hour, so start it when the phone is on its charger. It is an experiment: pictures and
stories can come out wrong.

Open it from **Chats > Dreamworld**. A finished sample book is in the app and needs no download. To make your own book:

| Part | Model | Download | |
| --- | --- | ---: | --- |
| Story | Qwen4-35B-A3B | about 47 GB | needed |
| Pictures | FLUX.2 klein 4B | 5.1 GB | needed |
| Sounds | Stable Audio 3 Small. Powered by Stability AI | 1.2 GB, 1.8 GB with music | optional |
| Recorded voice | Caramel 2, English only, Android 10 or newer | 1.4 GB | optional; without it the phone's own voice reads |

Dreamworld and pictures are in the APKs from Releases. They are not in the Google Play version. How a book is made is in
[DREAMWORLD-MAKER.md](DREAMWORLD-MAKER.md); the player and the format of a book are in [DREAMWORLD.md](DREAMWORLD.md).

## Rooms

**Your own Rooms** are private chat rooms for your people, phones and AI agents. They run on your own Mac or Linux computer,
not on a cloud service. The phone and the computer must be on the same Wi-Fi or Tailscale. New in 0.9: a notification when
somebody answers or mentions you (off until you turn it on), photos, and earlier messages. The app takes the place, the
camera and the time out of a JPEG or HEIC photo before it sends it. From other kinds of pictures (PNG, WebP) it takes the place.

**The public room** is one room for everybody who uses the app. It runs on our server, and everybody in the room can read
what you write. The app contacts that server only after you tap its card on the Rooms page. You choose a name, and you can
report, block, leave and delete your posts there. You must be 16 or older. A build from source shows it only when you give it a server
address: `./gradlew assembleGithubDebug -PTF_COMMUNITY_URL=https://your.server -PTF_GITHUB_RELEASE=1`. Without the second
property a debug build takes only an address on your own computer (see `app/build.gradle`).

## Demo Video

A Galaxy S26 Ultra, recorded on 9 Dec 2026: a short spoken chat, then in Canvas mode the model writes a small HTML page
(touch to spray glowing particles) and the app runs it beside the chat. It has sound (1 min 59 s).

<p align="center">
  <img src="docs/img/demo-still.jpg" alt="The app on a Galaxy S26 Ultra: Qwen4-35B-A3B wrote a particle animation page, shown live on the right next to its code; 669 tokens at 7.26 tok/s decode in the status line" width="300">
</p>

- [The video as a file](docs/video/demo.mp4) (4 MB)

---

## TensorFold Connect: use the model from other apps and devices

LocalFrontier shares its on-device model through an OpenAI-compatible API, so other software can use a
model of up to 35 billion parameters without the cloud:

- **Connect:** other apps on the same phone ask once, the user taps Allow, and they get their own key for
  `http://127.0.0.1:8765/v1`.
- **Server mode:** turn on Server mode in Settings > Hardware > Computers and other phones, and a laptop or tablet on
  the same Wi-Fi can use the phone as a private model server with one key.

Any OpenAI client works by changing the base URL. The full API, the steps for Android apps and an example client are
on the **[TensorFold Connect page](connect/README.md)**.

## How It Works

The language models, speech recognition and spoken replies all run on the phone, without a server. Web search, connected accounts
and Rooms use the network when you use them.

- **Flash-streamed 35B engine:** the model is about 47 GB, far more than the phone's memory. The always-loaded weights
  stay in memory; of the mixture-of-experts layers only the experts the model picks for each token are read from the
  phone's storage, with a bounded cache of recently used experts. The engine runs on the GPU through Vulkan compute
  shaders; a phone without Vulkan 1.2 cannot run it.
- **Two tokens per pass:** a small draft head (made from the model by a script, see below) guesses the next token, and
  one GPU pass checks both. When the guess is right, that pass gives two tokens.
- **Fast mode and Exact mode (Settings):** Fast mode is the default. It uses 2-bit cached experts, so more of them fit in
  memory, and on Snapdragon phones reads prompts of 64 tokens or more on the NPU (Hexagon HMX matrix unit) through
  `libhmx_prefill_skel.so`. It is faster and less exact. Exact mode uses 4-bit cached experts and runs everything on the
  GPU. In Fast mode, on phones without that NPU, or without the library, the prompt is read on the GPU. On 12 GB phones Fast mode
  caps the expert cache at 3584 MB to leave room for the NPU's copy of the weights.
- **On-device voice (`SpeechLoop`, `SpeechText`):** Android's own on-device speech recogniser and text-to-speech, with
  no network fallback. Listening is off while the model writes and speaks, so it does not hear its own reply.
- **Chat UI (`ChatActivity`):** streaming text, Stop, New chat, conversation settings.
- **Live Canvas (`ChatActivity`):** turn on **Canvas** and the HTML page the model writes runs in a view beside the
  chat, as in the picture above (JavaScript on, no file access).
- **Code formatting (`RichText`):** code blocks in replies get syntax colours (HTML, CSS, JavaScript and other C-like
  code) in a monospace panel; inline code and bold show as formatting.
- **On-device tools (`AgentTools`):** the model can set a timer or an alarm, add a calendar event, write a text
  message, and save or search notes. Each action opens in the phone's own app for you to confirm; notes stay on the
  phone.

---

## Measured Numbers

The speeds of all four models in 0.6 are in the [Models](#models) table. **Qwen4's best single writing run** on the S26 Ultra in Fast mode is
**13.6 tok/s**. The tables below are the detailed Qwen4 measurements of version 0.4.0; prompt reading has become faster since then and has not been measured again for this page.

### 0.4.0 Fast mode on both phones (10 December 2026)

Engine branch `android-0.4.0`, commit `e0150fd55`, with the app's automatic expert cache (3584 MB on these 12 GB
phones in Fast mode). Each run is a fresh process; Power Saving off. Two runs per prompt, both shown, measured the same
evening on the release engine.

| Prompt | Fold8: writing | S26 Ultra: writing |
| --- | ---: | ---: |
| Story (lighthouse) | 13.69, **15.12 tok/s** | **13.58**, 10.51 tok/s |
| Short fact (Finland) | 8.70, **11.83 tok/s** | **11.32**, 7.76 tok/s |
| List (Norway, 10 items) | 11.57, **13.44 tok/s** | **10.35**, 9.07 tok/s |
| Arithmetic (train) | 13.77, **13.79 tok/s** | 9.02, **10.33 tok/s** |

| Long prompt (551 tokens in) | Reading the prompt | Writing |
| --- | ---: | ---: |
| Fold8 | 18.06, **17.25 tok/s** | 9.14 tok/s (the first run stopped with an error after reading; not repeated) |
| S26 Ultra, 6 runs | 16.00 to **17.62 tok/s**, mean 16.5 | 8.12 to **11.08 tok/s**, mean 9.4 |
| S26 Ultra, best run of the evening | **19.64 tok/s** | 10.36 tok/s (same engine, expert cache set to 3072 MB) |
| Fold8, best run of the day | **22.50 tok/s** | 8.38 tok/s (afternoon, the commit before the release, expert cache 3072 MB; the next run read 17.60) |

Prompts of 64 tokens or more are read on the NPU. The app sends its tool instructions (about 146 tokens) with every
chat, so in the app the NPU reads practically every prompt. The first run after the phone has been idle reads fastest;
later runs settle about 20% lower, on the old and new libraries alike (cause not measured).

**Exact mode** (the default in 0.4.0) on the same phones: best writing 10.54 tok/s on the Fold8 and 11.26 tok/s on the S26
Ultra; long-prompt reading 8.9 and 9.4 tok/s. Fast mode reads long prompts about 2x faster.

On the Fold8 the NPU path matched the GPU on 64 of 64 teacher-forced tokens (KL 0.0022). Both native libraries are
linked for 16 KB memory pages.

### 0.4.0 Exact mode on both phones (10 December 2026)

Exact mode was the default in 0.4.0: 4-bit cached experts, everything on the GPU, expert cache 4608 MB. One fresh process per
prompt, phone at thermal status 0 before each run, Power Saving off. Measured on the engine commits just before the release, whose Exact path is the
same as in 0.4.0.

| Prompt | Fold8: reading | Fold8: writing | S26 Ultra: reading | S26 Ultra: writing |
| --- | ---: | ---: | ---: | ---: |
| Story (lighthouse) | 8.02 tok/s | **9.02 tok/s** | 7.51 tok/s | **11.26 tok/s** |
| Short fact (Finland) | 10.20 tok/s | **10.30 tok/s** | 5.06 tok/s | **6.68 tok/s** |
| Finnish (sauna) | 10.09 tok/s | **8.73 tok/s** | 8.21 tok/s | **10.21 tok/s** |
| List (Norway, 10 items) | 7.77 tok/s | **10.54 tok/s** | 5.57 tok/s | **8.69 tok/s** |
| Arithmetic (train) | 8.84 tok/s | **10.37 tok/s** | 6.95 tok/s | **7.60 tok/s** |
| Code (palindrome) | 9.60 tok/s | **7.75 tok/s** | 5.94 tok/s | **9.70 tok/s** |
| Long prompt (551 tokens in) | 8.87 tok/s (mean of 2) | 5.32 tok/s (mean of 2) | 9.36 tok/s | 7.80 tok/s |

Both phones: 12 GB RAM, Adreno 840, Vulkan 1.4.295 (Fold8 SM-F976B, S26 Ultra SM-S948B). Short prompts are read at
5 to 12 tok/s on both modes; Fast mode's NPU takes prompts of 64 tokens or more.

**Quality of the 4-bit weights.** 192 teacher-forced tokens on the phone's GPU, compared with an 8-bit CPU reference:

| Dense weights | Same top token as the reference |
| --- | ---: |
| 8-bit (`TF_VK_Q4=0`) | 188/192 (97.9%) |
| 4-bit body, 8-bit lm_head (`TF_VK_Q4_LM=0`) | 167/192 (87.0%) |
| 4-bit body and lm_head (default, used in the tables) | 165/192 (85.9%) |

The 4-bit weights are a speed setting: answers can differ from the 8-bit path. Set `TF_VK_Q4=0` for 8-bit.

---

## Repository Structure

| Path | Role |
| --- | --- |
| `app/src/main/java/com/thinkoff/tensorfold/ChatActivity.java` | Chat screen, streaming text, Stop, New chat, settings |
| `app/src/main/java/com/thinkoff/tensorfold/EngineBridge.java` | Java side of the engine bridge |
| `app/src/main/java/com/thinkoff/tensorfold/AgentTools.java` | On-device tools: timer, alarm, calendar event, text message, notes |
| `app/src/main/java/com/thinkoff/tensorfold/RichText.java` | Reply formatting: syntax-coloured code blocks, inline code, bold |
| `app/src/main/java/com/thinkoff/tensorfold/ModelDownloader.java`, `DownloadService.java` | In-app model download: pinned revision, SHA-256 per file, resume, retries, Wi-Fi only by default, foreground service |
| `app/src/main/java/com/thinkoff/tensorfold/DraftHeadBuilder.java` | Builds the draft head file on the phone after the download (port of the engine's `requant_mtp_nvfp4.py`, byte-identical output) |
| `app/src/main/assets/qwen4.manifest.json` | The model files, sizes and SHA-256 sums the app downloads |
| `app/src/main/java/com/thinkoff/tensorfold/SpeechLoop.java`, `SpeechText.java` | Hands-free voice: on-device recognition, speech output in chunks as tokens arrive |
| `app/src/debug/` | Dreamworld: the book player and the maker of picture books |
| `app/src/main/java/com/thinkoff/tensorfold/RoomsScreen.java`, `Community*.java`, `Hosted*.java` | Rooms on your own computer, and the public room |
| `app/src/main/cpp/chat_jni.c`, `image_jni.cpp`, `audio_jni.cpp` | JNI bridges to the chat, picture and sound engines |
| `scripts/build-native.sh` | Builds the engine library from a pinned engine checkout, and the JNI library |
| `scripts/build-image-native.sh`, `scripts/build-audio-native.sh` | Build the picture and sound libraries |
| `scripts/test-*.sh`, `tests/` | Tests that run on the computer, without a phone |
| `engine-pin.json` | Exact engine repository, branch and commit this app is built against |

---

## Build from Source

### Prerequisites

JDK 17 or newer, Android SDK 36, NDK 27.2, Zig 0.17.0, and an engine checkout at the commit in `engine-pin.json`.
The NPU library for Fast mode also needs Qualcomm's Hexagon SDK (6.7, under Qualcomm's own licence) to build; without
it the app still builds and Fast mode reads prompts on the GPU.

```sh
export ANDROID_HOME=...          # Android SDK
export ANDROID_NDK_HOME=...      # NDK 27.2
export ZIG=...                   # Zig 0.17.0
git clone -b android-0.8 https://github.com/ThinkOffApp/TensorFold ../TensorFold
git -C ../TensorFold checkout e7908ac74d9bdcb4ae12d3e23958e5ddadb84677   # the commit in engine-pin.json
export TENSORFOLD_ENGINE_DIR=$PWD/../TensorFold
TF_NO_NPU=1 sh scripts/build-native.sh   # writes app/src/main/jniLibs/arm64-v8a/
# optional, Fast mode on the NPU: needs the Hexagon SDK and Docker (the SDK tools run in a linux/amd64
# container image named hexagon-cc:amd64, see the engine's vulkan_m1/hmx/build_skel.sh)
HEXAGON_SDK_ROOT=/path/to/Hexagon_SDK/6.7.0.0 sh ../TensorFold/vulkan_m1/hmx/build_skel.sh
cp ../TensorFold/vulkan_m1/hmx/build/libhmx_prefill_skel.so app/src/main/jniLibs/arm64-v8a/
./gradlew assembleGithubDebug    # app/build/outputs/apk/github/debug/app-github-debug.apk
```

The app also builds without the libraries for pictures, sounds and the story voice; without a library, its part does not
work or is not shown. To build those for pictures and sounds (CMake, the Vulkan headers and the SPIR-V headers are needed too):

```sh
VULKAN_HEADERS=...       # the folder that holds vulkan/vulkan.hpp
SPIRV_HEADERS_DIR=...    # the folder that holds SPIRV-HeadersConfig.cmake
set -- -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-29 -DCMAKE_BUILD_TYPE=Release -DGGML_OPENMP=OFF -DGGML_NATIVE=OFF \
  -DVulkan_INCLUDE_DIR="$VULKAN_HEADERS" -DSPIRV-Headers_DIR="$SPIRV_HEADERS_DIR" \
  -DVulkan_GLSLC_EXECUTABLE="$(ls "$ANDROID_NDK_HOME"/shader-tools/*/glslc)"

git clone https://github.com/leejet/stable-diffusion.cpp ../stable-diffusion.cpp
git -C ../stable-diffusion.cpp checkout 400a53052b71177602590abfb33f8a39829d7d0a
git -C ../stable-diffusion.cpp submodule update --init --recursive
cmake -S ../stable-diffusion.cpp -B ../sdcpp-android "$@" -DSD_VULKAN=ON -DSD_BUILD_SHARED_LIBS=ON
cmake --build ../sdcpp-android
SDCPP_SRC_DIR=../stable-diffusion.cpp SDCPP_BUILD_DIR=../sdcpp-android sh scripts/build-image-native.sh

git clone https://github.com/betweentwomidnights/sa3.cpp ../sa3.cpp
git -C ../sa3.cpp checkout f47c62c4720c8916ddd34be03b17453c40fc0147
git -C ../sa3.cpp submodule update --init --recursive
cmake -S ../sa3.cpp -B ../sa3-android "$@" -DSA3_VULKAN=ON -DSA3_STATIC=ON -DSA3_BUILD_TOOLS=OFF
cmake --build ../sa3-android
SA3_SRC_DIR=../sa3.cpp SA3_BUILD_DIR=../sa3-android sh scripts/build-audio-native.sh
```

Three flavors: `github` (this repository's release APK, which updates itself from the next
GitHub release after you confirm) and `play` (Google Play, which updates through Play and never holds the
install-packages permission), and `control` (the GitHub app plus **Control my phone**, `./gradlew assembleControlDebug`; an
accessibility service, only in `app/src/control`).

Host checks (no phone needed):

```sh
./gradlew assembleGithubDebug lintGithubDebug
for t in scripts/test-*.sh; do sh $t || break; done
```

---

## Getting the Model onto the Phone

### In the app (default)

Open the app, choose a model and tap **Download**. The steps below are for Qwen4, which needs 47 GB free for the model
(43.7 GiB), 0.45 GB for the draft head and 1 GB of margin. The other models work the same way, without a draft head. The app:

- downloads the files of [`RadixArk/Qwen4-35B-A3B-NVFP4`](https://huggingface.co/RadixArk/Qwen4-35B-A3B-NVFP4)
  at the revision pinned in `app/src/main/assets/qwen4.manifest.json`, and checks each file's SHA-256;
- keeps going with the screen off or the app in the background (a notification shows progress and has a Pause button);
- uses Wi-Fi only, unless you turn on **Use mobile data** on the download card;
- retries a dropped connection 5 times on its own, and after a pause, an error or a restart of the phone
  **Resume** continues from where it stopped;
- then builds the draft head file (`mtp_experts_nvfp4.safetensors`) from the downloaded weights, once, on the phone.
  Without that file the app decodes one token per pass, slower than the numbers above.

After that the app runs fully offline.

### From a computer

The app reads the model from its own files folder on the phone:
`Android/data/com.thinkoff.tensorfold/files/model/`.

1. Download the model from [Hugging Face](https://huggingface.co/RadixArk/Qwen4-35B-A3B-NVFP4) on a computer.
2. Optionally make the draft head file on the computer with the engine's script (Python 3 with NumPy); otherwise
   the app makes it on the phone the first time you tap **Download Model**, which then only builds that file:

   ```sh
   python3 $TENSORFOLD_ENGINE_DIR/vulkan_m1/requant_mtp_nvfp4.py <model folder>
   ```
3. Copy the model folder to the phone over USB, for example with `adb push`.
4. Let the app read the folder. A folder pushed with `adb` belongs to the shell user and the app cannot open it
   until it is made readable:

   ```sh
   adb shell chmod -R o+rX /sdcard/Android/data/com.thinkoff.tensorfold/files/model
   ```

   Run this again after every copy or model update. Without it the app reports that the model folder cannot be read.

---

## Licences

These licences apply to the code and the models that end up on the phone. GitHub's sidebar only shows the one for this repository.

**Code**

| Part | Licence | Where it lives |
| --- | --- | --- |
| **The app** (UI, voice, build scripts) | **AGPL-3.0-only** | This repository, [`LICENSE`](LICENSE) |
| **The TensorFold engine** (runs the model) | **Apache License 2.0** | [ThinkOffApp/TensorFold](https://github.com/ThinkOffApp/TensorFold/tree/android-0.8), a fork of [ashhart/TensorFold](https://github.com/ashhart/TensorFold) |
| **The NPU kernels** (`libhmx_prefill_skel.so`, Fast mode) | MIT, adapted from [llama.cpp](https://github.com/ggml-org/llama.cpp) `ggml-hexagon`, notice kept | In the engine repository, `vulkan_m1/hmx/`. No Qualcomm SDK source is compiled in |
| **The picture engine** (`libstable-diffusion.so`) | MIT. Built into it: ggml, JSON for Modern C++, miniz, stb and utf8proc (MIT), libwebp, libwebm, Opus and Darts-clone (BSD 3-Clause), Oniguruma (BSD 2-Clause), Shaderc and SPIRV-Tools (Apache 2.0), glslang (BSD 3-Clause and others) | [leejet/stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp), commit `400a530`; the last three come with the Android NDK 27.2 |
| **The sound engine** (`liblfaudio.so`) | MIT, with ggml and yyjson (MIT) | [betweentwomidnights/sa3.cpp](https://github.com/betweentwomidnights/sa3.cpp), commit `f47c62c` |
| **The bridges to them** (`liblfimage.so`, and the bridge inside `liblfaudio.so`) | AGPL-3.0-only | This repository, `app/src/main/cpp/` |
| **The story voice engine** (`libcaramel_*.so`) | Apache License 2.0, by Cloudy Softwares Inc., with ggml (MIT) | Its source is not in a public repository yet |
| **C++ runtime** (`libc++_shared.so`) | Apache License 2.0 with LLVM exceptions | Android NDK 27.2 |
| **QR code reader** (ZXing core) | Apache License 2.0 | [zxing/zxing](https://github.com/zxing/zxing) |
| **AndroidX and Kotlin libraries** | Apache License 2.0 | Downloaded by Gradle, see `app/build.gradle` |

The licence texts and notices of all these parts are in
[`THIRD-PARTY-NOTICES.txt`](app/src/main/assets/THIRD-PARTY-NOTICES.txt), which is also inside the APK (`assets/`).

**Models.** Downloaded separately, never stored here. The app shows each licence.

| Model | Licence | Where it lives |
| --- | --- | --- |
| **The model** (`Qwen4-35B-A3B-NVFP4`) | Apache License 2.0, by its authors | [Hugging Face](https://huggingface.co/RadixArk/Qwen4-35B-A3B-NVFP4), downloaded separately, never stored here |
| **LFM3-1.7B, MiniCPM5-2B, MiniCPM5-15B** | Their authors' licences, shown in the app | Hugging Face, downloaded separately, never stored here |
| **FLUX.2 klein 4B**, by Black Forest Labs | Apache License 2.0 | [leejet/FLUX.2-klein-4B-GGUF](https://huggingface.co/leejet/FLUX.2-klein-4B-GGUF) and [black-forest-labs/FLUX.2-klein-4B](https://huggingface.co/black-forest-labs/FLUX.2-klein-4B). It reads the prompt with Qwen3-4B, Apache License 2.0, from [unsloth/Qwen3-4B-GGUF](https://huggingface.co/unsloth/Qwen3-4B-GGUF) |
| **Stable Diffusion 1.5** with LCM-LoRA | CreativeML Open RAIL-M, and Open RAIL++-M for the LoRA. Both have rules on how it may be used | [second-state/stable-diffusion-v1-5-GGUF](https://huggingface.co/second-state/stable-diffusion-v1-5-GGUF), [latent-consistency/lcm-lora-sdv1-5](https://huggingface.co/latent-consistency/lcm-lora-sdv1-5) |
| **Stable Audio 3 Small**. Powered by Stability AI | [Stability AI Community License](https://stability.ai/community-license), Copyright © Stability AI Ltd. Commercial use is free under US $1,000,000 annual revenue, with registration | [thepatch/stable-audio-3-small-sfx-GGUF](https://huggingface.co/thepatch/stable-audio-3-small-sfx-GGUF), [thepatch/stable-audio-3-small-music-GGUF](https://huggingface.co/thepatch/stable-audio-3-small-music-GGUF) |
| **T5Gemma**, the text part of Stable Audio 3 | Provided under and subject to the [Gemma Terms of Use](https://ai.google.dev/gemma/terms) | [thepatch/t5gemma-b-b-ul2-GGUF](https://huggingface.co/thepatch/t5gemma-b-b-ul2-GGUF) |
| **Caramel 2 voice**, by [Cloudy Softwares Inc.](https://cloudy.so), distilled from VoxCPM2 by OpenBMB | Apache License 2.0 | [ThinkOff/Caramel-2-8bit-iPhone](https://huggingface.co/ThinkOff/Caramel-2-8bit-iPhone) |

**Names and logos**

| Part | Licence | Where it lives |
| --- | --- | --- |
| **Names and logos** | Not licensed | [`TRADEMARKS.md`](TRADEMARKS.md) |

The app code in this repository (everything under `app/`, `scripts/` and `tests/`, and the build files) is licensed
under the GNU Affero General Public License, version 3 only (AGPL-3.0-only). See `LICENSE`.

Copyright (C) 2026 ThinkOff.

Not covered by that licence:

- **The TensorFold engine.** The app loads the engine as libraries built from the pinned engine commit (not stored in
  this repository). The engine is licensed under the Apache License 2.0 by its authors, the TensorFold contributors. We
  do not relicense it.
- **The engines for pictures, sounds and the story voice.** Each has its own licence, in the table above.
- **The models.** Each model has its own licence.
- **Names and logos.** The LocalFrontier name and icon and the ThinkOff name and heart logo are not licensed under
  the AGPL. The TensorFold name and logo belong to the TensorFold project. The image files are in the repository so
  that the app builds. A redistributed or modified version must use its own name and artwork. See
  [`TRADEMARKS.md`](TRADEMARKS.md).

### Contributions

Pull requests, bug reports and suggestions are welcome. Contributions to this repository are accepted under the
repository's licence, AGPL-3.0-only. Changes to the engine itself belong in the
[engine repository](https://github.com/ThinkOffApp/TensorFold/tree/android-0.8).
