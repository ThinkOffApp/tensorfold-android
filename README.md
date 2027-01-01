# LocalFrontier Emmanuel Edition

**0.8.0 development branch · Android · Galaxy S26+** · [Draft release notes](RELEASE_NOTES.md) · Published build: 0.7.3-beta35

Emmanuel Edition is an unofficial fork of LocalFrontier for coding on your phone. Give Qwen4 access to NewTermux to edit files and run tests, or connect a coding client that supplies its own tools. You can inspect each tool call, follow Qwen4’s thinking and move a saved chat to another installation.

[Download Beta 35 and SHA-256](https://github.com/brianreborn/tensorfold-android/releases/tag/s26-beta35) · [Build the lab APK](s26/README.md#build-from-this-fork) · [Beta 35 setup](s26/BETA35.md) · [Local MCP guide](docs/local-dev-mcp.md) · [S26+ results](#performance-figures) · [Upstream README](#upstream-localfrontier)

> [!TIP]
> **Trying this fork?** The launcher shows **Emmanuel Edition**. This is a debug-signed testing build. Install the `githubDebug` APK (`com.thinkoff.tensorfold.lab`) and select Qwen4. The Play app stores its models separately. For local commands, open **Settings → Phone tools → MCP servers → Local MCP servers and setup** and follow the [NewTermux setup guide](s26/BETA35.md#in-app).

**Testing the development branch on a Galaxy A57?** Read the [model results and limits](docs/a57-validation.md). MiniCPM5-2B can return garbled text. MiniCPM5-15B took over six minutes to answer a short request.

## What this fork adds

### Switch Qwen4 checkpoints

The two [experimental v3.5 checkpoints](https://github.com/brianreborn/tensorfold-android/issues/32) use NVFP4 safetensors. Both still need a first load and reply on a phone. The app keeps earlier models and custom lists intact.

1. Finish the current request and save any settings. Tap the **model name** above the chat.
2. Choose **Qwen4 SC117 Abliterated v3.5** for the new SC117 version, or **Qwen4 UD v3.5** for the Unsloth base. Switching starts a new chat. Your previous conversation stays under **Chats**.
3. Review the storage estimate and tap **Download** or **Resume**. After setup, use **Settings → Check installed model**. Keep the old installation until you have verified the new one.
4. To return, tap the model name and choose **Qwen4-35B-A3B** for RadixArk or the name from your previous model list. Reopen the matching conversation from **Chats**.

Alternatively, paste either repository URL below into **Settings → Model list address** and confirm **Switch**. The app recognizes these two addresses locally. Other addresses still use the model-list format. Connect clients continue to select **qwen4-chat** or **qwen4-coder** against the weights selected on the phone.

| Selection and repository URL | Revision | Model folder |
| --- | --- | --- |
| [SC117 Abliterated v3.5](https://huggingface.co/BrianReborn/Qwen4-35B-A3B-SC117-abliterated-v3.5-NVFP4) | `48401d94fab0e7721fb0c854fd027b2465858ff0` | `model-sc117-qwen4-v35-nvfp4` |
| [UD v3.5 base](https://huggingface.co/BrianReborn/Qwen4-35B-A3B-UD-v3.5-NVFP4) | `a5213b7dfb258e7d81ceb6f94719146d346a1b1e` | `model-qwen4-v35-nvfp4` |

Each manifest totals **46.92 GB** before generated files and storage headroom. The v3.5 pair shares seven of eleven shards (27.10 GB). Shards 7–10 differ (19.78 GB). These savings apply between the two new variants. Budget for a full download when moving from an older checkpoint. Use **Clean up storage** to review reclaimable files before deleting anything.

### Code with Qwen4

- **Reasoning effort** sits in the status row above the composer. Select Off, Low, High or XHigh for Qwen4 with a single-choice radio list. The app remembers separate choices for each model and mode. [See defaults and small-model support](s26/BETA35.md#reasoning-controls).
- **Open a coding project** from **+ → Working directory**. Choose a NewTermux folder, reference files with `@` and let the model search, edit and verify changes. The chat remembers its working directory. [Project tools and examples](docs/local-dev-mcp.md#coding-projects)
- **Directory rules** can allow a specific file operation on a pattern such as `src/**/*.kt`. Use **Always allow** or **Always deny** for one tool in the current project chat. For commands, match the complete command with a pattern such as `git diff src/*.java`. Clear the pattern to allow unrestricted execution after a warning. Revoke rules under **+ → Project permissions**.
- **Prompt templates** let you choose separate defaults for Chat and Coder. The system prompt preview shows the complete assembled message, including the current model/mode and tool discovery text. Edit the composed prompt in the app or an external editor: generated sections have clear markers and are rebuilt when settings change; custom text outside them is kept. The editor settings offer Markor, Simple Text Editor, and Xed-Editor through F-Droid listings, or Vim, Neovim, and Nano through NewTermux after confirmation. [Prompt preview, rebuilding, and editor setup](docs/prompt-templates.md). Long-press **+ New** to browse saved templates.
- **Raw tool output** shows the full call name, compact JSON arguments and original stored result. Choose **Settings → Chat & coding options → Tool display → Raw**. Expand or collapse calls independently.
- **Coder mode** defaults to Low effort and uses a shorter default coding prompt. Coder uses your selected template and skips personal onboarding answers and instructions from model lists. Tool descriptions, workspace details and configured approval reminders still apply. Changing modes starts a new chat. A coding request can use up to 12 MCP calls by default, adjustable from 2 to 16. High remains available for difficult work.
- **Thinking controls** live in **Settings → Chat & coding options**. Qwen4’s thinking streams separately from the answer. Choose **Hidden**, **Collapsed initially** (default) or **Expanded initially**. Hidden affects display only. Reasoning remains in saved chats, exported archives and retained prompt turns, including tool calls. Select **Off** to request no new thinking. An experimental **Newline after `<think>`** switch, off by default and independent for Chat and Coder, adds a newline after the open thinking marker for ordinary Qwen4 turns; it does not alter Callo framing. A client that manages its own history must return each assistant message’s `reasoning_content` separately from `content`.
- **Thinking safety limit** stops long traces at roughly 2K, 4K, 8K (default) or 16K tokens. A separate repetition guard catches loops. With **Continue after a thinking stop** enabled, the app retries without thinking.
- **Coder input budget** is visible under **Settings → Coder mode** for Qwen4. The 64K default leaves 48,896 tokens for instructions, conversation and tool results after reserving 16,384 for the reply and 256 for formatting. Older 4K and 8K Coder selections revert to 64K. Choose 16K, 32K or 48K to reduce memory use. For long tool results, try 64K context, Auto input and a 4K reply (61,184 input tokens).
- **Context and reply limits** let you choose a 16K, 32K, 48K or 64K context. Auto gives thinking and the answer a combined quarter of that window, up to 16,384 tokens. Preview the budget or set input and reply limits separately. Older turns drop out of the model input while the saved chat stays intact.

### Save and move a conversation

- **Export** a single chat from **Chats**. Long-press the conversation, choose **Chat details → Export ZIP**, then pick where to save it. The ZIP contains the saved conversation, so review it before sharing.
- **Import** with **Chats → Import ZIP**. Select a TensorFold chat archive to open it as a new chat. The original stays intact.
- **Resume with cached context** when available. An active Qwen4 chat can include a snapshot of its attention cache (KV). Import checks the model ID, revision and cache format. If the snapshot is missing or incompatible, the app rebuilds the cache from the messages.

### Connect and control tools

- **Local MCP servers** run in NewTermux. Use Termux for commands and files, adbmcp for connected Android devices, zword for documents and binaries, and mcp-socket for TCP connections. Each service has its own switch and progress indicator. For Android downloads, [install Termux:API from LocalFrontier](docs/local-dev-mcp.md#android-downloads-in-newtermux).
- **Bring your own agent.** Connect an OpenAI-compatible Chat Completions client to port 8765. The phone generates replies and function calls. The client executes its own functions and returns results by call ID. The endpoint supports [required and named functions](connect/README.md#client-functions-on-android), streaming text and buffered tool responses with keepalives. Request independent calls together or set `parallel_tool_calls` to `false` for one at a time. LAN access is optional and uses a server key.
- **Find tools** under **+ → Browse tools**. Search by name, provider or description, then tap a match to inspect its arguments and permissions.
- **Review tool calls.** Tap a call to see its arguments and result, or turn on **Expand tool calls**. Tool details remain selectable and copyable in pretty or raw view. Review project requests in chat. Other MCP requests also accept notification approvals and saved rules for a tool, a provider or all providers. The **Tools** switch turns off built-in and MCP tools together.
- **Streaming controls.** The status row shows **↓** while following new output and **⏸** when paused. Scroll up to pause. Scroll back to the bottom or tap **⏸** to resume. Jump to top stays in the chat menu. A new prompt also resumes follow.

<details>
<summary>How Qwen4 discovers and calls MCP tools</summary>

- **On-demand discovery** starts with three functions and a provider table. Coder mode also includes eight core functions when a project is open. `list_tool_providers` shows providers and observed counts. `list_tools` lists available tools for one provider or all of them. `search_tools` filters names and descriptions with case-insensitive patterns; `foo`, `*foo`, `__foo` and `*__foo` can all find tool `foo`. Provider filters `zword`, `zword__`, `zword__*` and `zword*` select the same provider. Group independent lookups or independent actions. One expandable widget tracks the group from `0/N` to `N/N`. Each call retains its own permission check and result. Chat executes them in order and resumes after the group finishes. Large results become a compact name index for the model.
- **Tool names.** Use the qualified name, such as `adbmcp__list_devices`. Its unqualified name, `list_devices`, works only when unique across available tools. Look up the arguments with `search_tools` and `{"name":"adbmcp__list_devices"}`.
- **Visibility.** Disabled or fully denied providers remain visible in `list_tool_providers`. Their tools are excluded from listings and searches.

</details>

### Manage models and performance

- **Shared Qwen4 storage.** The default Qwen4 model and variants from custom lists share weight files when their hashes and sizes match. Confirm migration before files move. Editable `model-files.tsv` maps keep each variant's logical filenames independent.
- **Moving from upstream?** [Preview, copy or move installed models over ADB](#bring-models-from-upstream) without downloading the weights again.
- **Storage cleanup** shows usage, shared files and reclaimable space. Review unused shards and rebuilt expert files before removal. Open cleanup from the download flow or Android's **Manage space**.
- **Callo quick answers** can handle eligible questions, test output and simple decisions. Optional Callo reasoning gives uncertain decisions a second pass. Open **Advanced settings → Callo tuning** to adjust confidence, retry budgets and the input limit for a second pass. With coder mode enabled, a notice explains why some replies can skip Qwen4 thinking.
- **Development lab** compares three strategies on the same phone. Turn on **Diagnostics**, choose **Do the test** and review the active settings before starting. Track elapsed time, available memory and thermal status, then open charts or share a ZIP. See the [test guide](s26/BETA35.md#development-lab).
- **Tuning and diagnostics.** Choose Adaptive, Performance or Maximum fidelity decoding, adjust the expert cache or use memory saver. The dense engine currently supports 4K context. On-device diagnostics include coding tests, profile exports and [comparison charts](s26/BETA-CHRISTMAS.md).

### Everyday use

- Share text from another Android app into the composer. Automation can add `com.thinkoff.tensorfold.extra.DO_SUBMIT=true` to an `ACTION_SEND` intent.
- Choose **Live** for immediate output, **Smooth** for even pacing or **Phosphor** for the xscreensaver-style green phosphor fade.

---

## Upstream LocalFrontier

The original app overview, device compatibility notes and benchmarks below describe upstream LocalFrontier. For Emmanuel Edition, see the [fork build instructions](s26/README.md#build-from-this-fork) and [Galaxy S26+ measurements](#performance-figures).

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

Download the upstream [LocalFrontier 0.9.1 release](https://github.com/ThinkOffApp/tensorfold-android/releases/tag/v0.9.1) or join the Google Play beta at [localfrontier.app](https://localfrontier.app). For Remote voice control, choose `LocalFrontier-0.9.1-control.apk` from the same release.

For this fork’s lab features, [build the `githubDebug` app](#build-from-source) and follow the [test setup guide](s26/BETA35.md).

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
| `docs/chat-tools-framework.md` | How built-ins, `PhoneControl`, connectors, and MCP share one parse path |
| `app/src/control/.../PhoneControl.java` | Control flavor: phone-access tools (`toolLines` + `handles` + `run`; pattern for new integrations) |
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

JDK 17 or newer, Android SDK 36, NDK 27.2, Zig 0.17.1, and an engine checkout at the commit in `engine-pin.json`.
The lab packaging check requires `libhmx_prefill_skel.so`. To build it yourself, use Qualcomm’s Hexagon SDK 6.7 under its own licence. Phones without a supported NPU read prompts on the GPU.

```sh
# On the configured build host, scripts/setup-android-env.sh supplies defaults.
# Override ANDROID_HOME, ANDROID_NDK_HOME, NDK_HOST_TAG or ZIG for another layout.
git clone --branch integration/post-0.8.0 https://github.com/brianreborn/TensorFold ../TensorFold
git -C ../TensorFold checkout --detach "$(sed -n 's/.*"commit": *"\([0-9a-f]*\)".*/\1/p' engine-pin.json)"
export TENSORFOLD_ENGINE_DIR="$PWD/../TensorFold"
# If needed, build the NPU library first with the Hexagon SDK and hexagon-cc:amd64 image.
# HEXAGON_SDK_ROOT=/path/to/Hexagon_SDK/6.7.0.0 sh ../TensorFold/vulkan_m1/hmx/build_skel.sh
# Alternatively, set HMX_SKEL to a compatible prebuilt libhmx_prefill_skel.so.
# TF_NO_NPU=1 sh scripts/assemble-github-debug.sh builds without the NPU library.
sh scripts/assemble-github-debug.sh
# app/build/outputs/apk/github/debug/app-github-debug.apk
```

The one-step script uses the Linux compatibility environment at `/compat/ubuntu` for Gradle on the development host. It builds native code first, then checks the packaged ABI and HMX library. An adjacent `../s26-engine` checkout at the pin is detected automatically. Use `--skip-native` only when intentionally reusing matching libraries. Profile guidance is off by default.

The lab build is `github` (`com.thinkoff.tensorfold.lab`): the release APK, the abliterated model list, sideload updates, and **Control my phone**. `play` is the Google Play channel and is not the lab target. `control` keeps the same phone-control sources under the older package id.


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

Host checks (no phone needed):

```sh
./gradlew assembleGithubDebug lintGithubDebug
for t in scripts/test-*.sh; do sh $t || break; done
```

### Device tests

The JUnit and UI Automator suite checks chat controls, the model picker and MCP settings through Android accessibility. It saves the test log and XML hierarchy under `build/accessibility-e2e/<device>/`. It captures no screenshots.

Pair and unlock the phone, install the lab APK, and replace `SERIAL` with its identifier from `adb devices -l`. Run the first command for UI, storage, transfer and GPU identity checks without inference. For inference, install and select the named model first.

```sh
sh scripts/test-accessibility-e2e.sh SERIAL
sh scripts/test-accessibility-e2e.sh SERIAL LFM3-1.7B orange 300
sh scripts/test-coding-project.sh SERIAL 1
```

The second command checks for the word `orange` in the answer and allows 300 seconds for generation. It also checks Copy. The last command runs one scripted project repair and requires NewTermux. See the [device test notes](docs/a57-validation.md#device-coverage). The wrappers dim the display, keep it awake during testing and check that the original settings are restored afterward.

**Use the wrapper on phones with saved data.** It builds both APKs, updates them in place with `adb install -r` and launches AndroidJUnitRunner directly. Gradle’s `connectedGithubDebugAndroidTest` can uninstall the app and delete its models and chats. Reserve that task for disposable devices.

### Small-model benchmarks

With Python 3, ADB and the Android NDK available, run the following from the repository root. Build the native libraries first and install the model files on the phone. The script uses `ANDROID_NDK_HOME` and defaults to the Linux NDK host tools. Set `ANDROID_CC` to use another Android arm64 compiler.

```sh
sh scripts/test-small-models.sh SERIAL lfm3-1.7b minicpm5-2b
```

The probe sends three prompts per model through the app’s native chat library. It compares plain and profile-guided (PGO) Vulkan dispatch, alternating which runs first. Both use the GPU. Each request starts a new process with a 48-token limit. The operating system may still cache weight files between runs.

Check `results.csv` and `results.jsonl` under `build/small-models/` for exact answers, first output latency, prompt and generation rates, peak process memory and thermal readings. A successful process exit only means inference finished. Check the `exact` column and raw replies before comparing speed. These tests bypass the app’s GPU check and chat UI.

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

The Qwen4 folders remain in place for their config, tokenizer and safetensors index. Checkpoint shards move to
`Android/data/<applicationId>/files/model-store/sha256/`; a shard with the same SHA-256 and size is stored only once
and can serve multiple Qwen4 variants. On upgrade, the app asks before moving shard files from the older `model/` and
`model-listed/` locations, verifies each move, and keeps the original usable if the user chooses **Later**. The app's
**Clean up storage** screen shows model storage use and reclaimable files, and Android's per-app **Manage space** entry
opens that same screen.

For a Qwen4 folder, `model-files.tsv` maps each logical shard name to its SHA-256, size and absolute physical path.
Advanced users can move a shard to another location readable by the app and update its `physical_path` entry; keep the
logical name, hash and size unchanged. The app preserves valid manual mappings when it updates the manifest map.

### Bring models from upstream

Install the lab APK alongside upstream and open it once. **Keep upstream installed** until you have verified the migration. From the repository root, preview the [migration script](scripts/migrate-upstream-models.sh) on the primary Android profile. Use `play` for Google Play or `github` for the upstream GitHub APK. Replace `SERIAL` with the device from `adb devices`.

```sh
adb -s SERIAL shell sh -s -- play < scripts/migrate-upstream-models.sh
```

Finish downloads and force stop both apps. Choose **one** transfer mode. Copy keeps upstream usable and needs room for a second copy. Move removes each source file after byte comparison and a read-access check as the debug app. It needs temporary space for the largest file.

```sh
adb -s SERIAL shell sh -s -- play --copy < scripts/migrate-upstream-models.sh
# Or, to retire the upstream installation
adb -s SERIAL shell sh -s -- play --move < scripts/migrate-upstream-models.sh
```

The script transfers the six supported model folders, including nested files and built weights. It skips chats and app settings and stops on occupied destination folders or existing source shard maps. If interrupted, leave both apps closed and repeat the same command. Each folder stays staged in the lab app's storage until complete. **Uninstalling either app during a move can lose files.**

Re-add any custom model list in the fork. Use **Check installed model** and try a prompt before uninstalling upstream. For Qwen4, confirm **Organize your Qwen4 storage** or use **Clean up storage → Move old Qwen4 shard files** to share matching shards.

### From a computer

The app reads the model from its own files folder on the phone:
`Android/data/<applicationId>/files/model/`. The `githubDebug` build uses `com.thinkoff.tensorfold.lab`; the Play
build uses `app.localfrontier.android`. The app reads its actual storage path from Android at runtime.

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
   adb shell chmod -R o+rX /sdcard/Android/data/com.thinkoff.tensorfold.lab/files/model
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

## Performance figures

### Galaxy S26+ · 26 December 2026

**One on-device lab run** used Qwen4 in Fast mode with Adaptive decoding, a 512 MiB expert cache and a 512 MiB shared checkpoint limit. The Galaxy S26+ (SM-S947U) had Beta 35 installed (version code 49). The lab still printed a fixed `build=31` label. “Beta 26” and “Beta 31” below identify strategies tested **inside that same APK**. This run predates the new Callo tuning controls. No separate upstream APK was timed.

Times are totals per arm across the same tasks. Percentages compare elapsed time with the Agent arm in the same table.

#### Short answers

Each arm answered 48 fresh questions with a 96-token answer limit. A direct reply skipped the full agent. The lab scored correctness separately.

| Arm | Correct | Direct replies | Total time |
| --- | ---: | ---: | ---: |
| Agent | 28/48 | 0/48 | 235.4 s |
| Beta 26 | 31/48 | 29/48 | 192.2 s |
| Beta 31 | 46/48 | 47/48 | 99.2 s |

The Beta 31 arm used **57.9% less time** than Agent on these questions. The lab also ran 12 earlier questions per arm, which are excluded from this table.

#### Coding tasks

Each arm tried six shell repairs twice, choosing among three proposed fixes, and completed eight HumanEval JavaScript functions with a 192-token limit. The cells show passes and elapsed time.

| Arm | Shell repairs | JavaScript | Combined time |
| --- | ---: | ---: | ---: |
| Agent | 11/12 · 270.3 s | 3/8 · 95.2 s | 365.5 s |
| Callo + code stop | 11/12 · 200.6 s | 3/8 · 96.6 s | 297.1 s |
| Hybrid + compact code | 11/12 · 90.1 s | 5/8 · 99.4 s | 189.5 s |

Hybrid + compact code used **48.1% less time** overall than Agent. The savings came from shell repairs. JavaScript took 4.2 seconds longer and passed two more tasks.

**Limits.** This was a single run on one phone. Indoor versus outdoor conditions were uncontrolled. The small, fixed tasks used no remote tools. These totals cannot predict sustained throughput or the time to finish an open-ended coding request.

### Earlier Galaxy S26+ measurements

On a **Galaxy S26+** running the Qwen4 listed variant in Fast mode, the first coding request read **1,622 tokens in 23.17 s** (70.0 tokens/s) and generated **179 tokens in 35.26 s** (5.05 tokens/s). That was the first tool lookup with a warm engine. A separate broad lookup of 298 tools returned **7,370 characters** to the model instead of the full **400,834 characters**, a **98.2% reduction** in text for that result. These are individual beta measurements. They do not measure completion time for a whole coding task.

The upstream [model table](#models) reports **7.8 tokens/s** for Qwen4 on the S26 Ultra with a best run of **13.6 tokens/s**. Hardware, model and prompt differ. Use the [paired test guide](s26/BETA-CHRISTMAS.md) to compare modes on the same phone.
