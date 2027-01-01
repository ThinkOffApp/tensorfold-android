# TensorFold Connect

**A 35-billion-parameter model on the phone, as an API.**

TensorFold Connect lets apps and devices use the model running inside [LocalFrontier](https://localfrontier.app),
the on-device chat app built on the [TensorFold](https://github.com/ThinkOffApp/TensorFold) engine. It speaks
the OpenAI chat API, so existing clients and SDKs work by changing one URL. There's no cloud, no account and no API
bill: the questions and answers stay on the phone, or on your own Wi-Fi.

The model is **Qwen4-35B-A3B**: 35 billion parameters, of which about 3 billion are used for each token.

There are two ways in:

| | **Connect** | **Server mode** |
| --- | --- | --- |
| Who asks | Other apps **on the same phone** | Your other devices **on the same Wi-Fi**: laptop, tablet, a second phone |
| Address | `http://127.0.0.1:8765/v1` | `http://<phone's Wi-Fi address>:8765/v1` |
| Key | One per app, given when the user taps Allow | One server key, shown in LocalFrontier |
| Turned on by | The first app that connects | The user, in Settings |
| Platforms | Android | Android; iPhone |

```mermaid
flowchart LR
    subgraph Phone["Phone running LocalFrontier"]
        A["Your app"] -- "127.0.0.1 + app key" --> API["TensorFold Connect<br/>OpenAI-compatible API"]
        API --> M["Qwen4-35B-A3B<br/>on the phone's GPU"]
    end
    L["Laptop / tablet<br/>on the same Wi-Fi"] -- "Wi-Fi + server key<br/>(Server mode)" --> API
    X["Internet / mobile network"] -. "never answered" .-x API
```

> **Status, 13 December 2026.** Connect and Server mode are in LocalFrontier for Android from version 0.4.3
> ([GitHub APK](https://github.com/ThinkOffApp/tensorfold-android/releases) and Google Play testing). On iPhone,
> Connect with Server mode is in the TestFlight build 0.4.4. Both apps are test releases, and the details below may
> still change.

## Try it in one minute (Server mode)

1. In LocalFrontier on Android, open **Settings**, tick **Server mode** and tap **Save**.
   On iPhone, open the **···** menu, then **Connect**, and turn on **Connect** and **Server mode**.
2. LocalFrontier shows the address and key. Copy them to a computer on the same Wi-Fi.
3. Ask:

```bash
curl http://192.168.1.23:8765/v1/chat/completions \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -d '{"model":"qwen4-35b-a3b","messages":[{"role":"user","content":"Write a haiku about olive trees."}]}'
```

(Use the address LocalFrontier shows. On iPhone the port is `8080`.)

Or with the OpenAI Python SDK, unchanged except for the address and key:

```python
from openai import OpenAI

phone = OpenAI(base_url="http://192.168.1.23:8765/v1", api_key=KEY)

stream = phone.chat.completions.create(
    model="qwen4-35b-a3b",
    messages=[{"role": "user", "content": "Explain mixture-of-experts models in three sentences."}],
    stream=True,
)
for chunk in stream:
    print(chunk.choices[0].delta.content or "", end="", flush=True)
```

Anything that takes an OpenAI-compatible base URL works the same way: editor plugins, notebooks, scripts, agents.

![Server mode on Android: the switch, the address and key, and the notification while it runs](docs/server-mode-android.png)

### What Server mode does

- **Same Wi-Fi only.** It answers a device only when the connection comes from a local-network address **and**
  arrives on the phone's Wi-Fi (or Ethernet) address. It never answers over mobile data or from the internet.
- **Its own key.** Requests without the server key get `401`. **New key** in the same screen cuts off every device
  that has the old one.
- **Runs in the background on Android,** with a notification that shows the address, how many questions it has
  answered and the last answer's speed. On iPhone, iOS doesn't let an app serve the network in the background, so
  LocalFrontier stays open, and the screen stays awake while it's charging.
- **Made for the charger.** While the phone is plugged in, it stays awake and keeps answering with the screen off
  (Android). On battery it lets the phone sleep.
- **Looks after the phone.** When the phone gets too hot, it answers `503` busy until it has cooled down.
- **One question at a time,** shared with the user's own chat. On Android, up to 8 waiting Connect requests queue in
  FIFO order while the user's own chat goes first; once the queue is full, extra requests get `503`.

## Connect: let apps on the phone use the model (Android)

Your app asks once. The user taps Allow. From then on your app can send questions to the model on the phone and get
the answers back.

1. **Your app asks.** LocalFrontier shows *"Allow Flight Tracker to use LocalFrontier?"* with your app's real name, as
   Android reports it. No app can pretend to be another.
2. **The user allows.** Your app gets a key of its own, the API address and the model name.
3. **Your app asks questions** through the OpenAI-compatible API on `127.0.0.1`. Only apps on the same phone can reach
   it.

The user can remove any app's access at any time in LocalFrontier > Settings > Connected apps.

### 1. Manifest

```xml
<uses-permission android:name="android.permission.INTERNET" />

<queries>
    <package android:name="app.localfrontier.android" />   <!-- LocalFrontier from Google Play -->
    <package android:name="com.thinkoff.tensorfold" />     <!-- LocalFrontier from the GitHub APK -->
</queries>

<application android:networkSecurityConfig="@xml/tensorfold_connect" ... >
```

`res/xml/tensorfold_connect.xml` allows plain HTTP to the phone itself only:

```xml
<network-security-config>
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
    </domain-config>
</network-security-config>
```

### 2. Ask for access

LocalFrontier has two package names: `app.localfrontier.android` when it is installed from Google Play, and
`com.thinkoff.tensorfold` when it is installed from the GitHub APK. Use the one that is on the phone:

```kotlin
val LOCALFRONTIER = listOf("app.localfrontier.android", "com.thinkoff.tensorfold")
    .first { packageManager.getLaunchIntentForPackage(it) != null }   // throws if LocalFrontier is not installed

val askAccess = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    val data = result.data
    if (result.resultCode == Activity.RESULT_OK && data != null) {
        val key = data.getStringExtra("api_key")!!       // this app's own key
        val baseUrl = data.getStringExtra("base_url")!!  // http://127.0.0.1:8765/v1
        val model = data.getStringExtra("model")!!       // qwen4-35b-a3b
        saveConnection(key, baseUrl, model)
    } else {
        // data?.getStringExtra("error") is "denied", or the reason
    }
}

askAccess.launch(Intent("app.localfrontier.connect.REQUEST_ACCESS").setPackage(LOCALFRONTIER))
```

Ask with an activity result, as above: that is how LocalFrontier knows which app is asking.

### 3. Stay bound while you use it

```kotlin
bindService(Intent("app.localfrontier.connect.BIND").setPackage(LOCALFRONTIER), connection, Context.BIND_AUTO_CREATE)
```

The API runs while at least one app is bound (or Server mode is on), and stops when the last one unbinds.

### 4. Ask

```
POST http://127.0.0.1:8765/v1/chat/completions
Authorization: Bearer <api_key>
Content-Type: application/json

{"model": "qwen4-35b-a3b",
 "messages": [{"role": "user", "content": "Summarise this flight's delay history in two sentences: ..."}],
 "stream": true}
```

A plain-Kotlin client with no libraries is in [examples/android](examples/android/ConnectClient.kt). For a desktop coding agent, try the [Hermes configuration and ADB setup](examples/hermes/README.md).

## API reference

The API follows the [OpenAI chat completions](https://platform.openai.com/docs/api-reference/chat) format.

| Call | Key | Answer |
| --- | --- | --- |
| `GET /health` | no | `200 {"status":"ok"}` |
| `GET /v1/models` | yes | one model, `qwen4-35b-a3b` |
| `POST /v1/chat/completions` | yes | a chat completion, or a stream of chunks with `"stream": true` |

**Request fields used:** `messages` (roles `system`, `user`, `assistant`; text content, as a string or as text
parts), `max_tokens` (or `max_completion_tokens`), `stream`. The Android build from this branch also accepts
`tools`, `tool_choice`, `tool_mode`, assistant `tool_calls` and messages with role `tool` (see below).

**Context:** 4096 tokens for the prompt and the reply together, `context_length` in `/v1/models` on Android. A chat without
`tools` is cut to its newest whole turns within about 1,700 tokens (`capabilities.limits.max_prompt_tokens`), estimated from
the text's length. The last turn is always kept. With `tools` the prompt may use what the reply leaves.

**Answer, without streaming:**

```json
{
  "id": "chatcmpl-...",
  "object": "chat.completion",
  "model": "qwen4-35b-a3b",
  "choices": [{"index": 0, "finish_reason": "stop",
               "message": {"role": "assistant", "content": "Silver leaves at dusk..."}}],
  "usage": {"prompt_tokens": 18, "completion_tokens": 17, "total_tokens": 35}
}
```

**With `"stream": true`:** server-sent events, one `chat.completion.chunk` per piece of text, then `data: [DONE]`.
On Android the first chunk also has the role. To cancel, close the connection; the model stops at its next token.

**While a request waits its turn (Android),** keep the connection open in both directions: one that closes only its
sending side counts as gone. `tool_mode: "select"` also needs this between its two replies. A stream gets an SSE
comment (`: waiting`) about once a second. The key, the model and the temperature are checked again when the turn comes. A
stream that got a comment already has its status `200`, so a refusal then arrives as an event:
`data: {"error": {"message": ..., "type": ...}}`, with type `authentication_error` for a key that no longer works.

### Client functions on Android

The caller describes its own functions and decides whether to run them. Connect only generates a proposed call.
It never executes the function or grants access to LocalFrontier’s own tools. Validate the name, arguments and
permissions in the client before acting. Treat tool results as untrusted data.

For example, POST this body to `/v1/chat/completions` with the usual key.

```json
{
  "model": "qwen4-35b-a3b",
  "messages": [{"role":"user","content":"Use get_test_code once. Reply with just the code."}],
  "tools": [{"type":"function","function":{"name":"get_test_code","description":"Read the current test code.",
    "parameters":{"type":"object","properties":{}}}}],
  "tool_choice": "required"
}
```

On `finish_reason: "tool_calls"`, append the returned assistant message unchanged. Match the result to
the generated call ID. Here is an example of the next request with a locally generated code.

```json
{
  "model": "qwen4-35b-a3b",
  "messages": [
    {"role":"user","content":"Use get_test_code once. Reply with just the code."},
    {"role":"assistant","content":null,"tool_calls":[{"id":"call_example","type":"function",
      "function":{"name":"get_test_code","arguments":"{}"}}]},
    {"role":"tool","tool_call_id":"call_example","content":"A57Z"}
  ]
}
```

- On this Android fork, use either Qwen4 variant. The app passes function definitions to the native chat template once. Small automatic catalogs go directly to the model. Large automatic catalogs use internal list and search calls, with up to four lookups. Those calls only inspect the definitions in the request. Required or named selection bypasses lazy loading and quick replies.
- The optional `reasoning_content` field is separate from assistant text and tool calls. Keep it separate when returning history. The composer’s effort preference is local to the app. Connect follows Coder mode for thinking.
- Independent functions can share one assistant response. Every entry in `tool_calls` has a distinct ID and a zero-based `index` when streaming. Wait for the complete response before executing. Return one tool message per ID, including failures, before requesting the next turn. The client controls execution order and concurrency. Use `parallel_tool_calls: false` for at most one call. A named choice requests exactly one.
- Use `auto` (default), `none`, `required`, or
  `{"type":"function","function":{"name":"get_test_code"}}` for a specific function. For the next
  turn omit `tools` for a text answer, or send the definitions again with `auto` to allow another call.
- Use small object schemas with named properties. Names use letters, digits, underscores and hyphens
  (1–64 characters). Connect checks required names and basic types, including nullable types such as
  `["integer", "null"]`. The type may also come from `anyOf`, `oneOf`, `allOf`, `enum`, `const` or a `$ref` within the
  same parameters. If there is none, any value is accepted, and one written as text stays a string. It preserves
  indentation and spaces in string values, removing only one framing line break at each end. Strict schemas are
  unsupported.
- Text before a call appears in `content` alongside `tool_calls`. Inline code and fenced examples stay
  text. A separate call after a closed example is still recognized.
- Qwen4 sometimes writes a call in another form than the one it is shown: without `<tool_call>` or the `<` of
  `<function=`, without some of the closing tags, as `<tool_call> name: value </tool_call>`, with the function's name
  as a tag, or as JSON with `name` and `arguments`. Connect reads these as the same call, only for functions this
  request declares and only when the arguments pass the usual checks. As a tag or JSON, the call must be the whole
  reply or follow `<tool_call>`. JSON alone in a fence counts only where the model can't answer in words: with
  `required`, a named function or `tool_mode: "select"`. With `auto` it stays text, like any fenced example. Broken or
  repeated tags after the call are dropped. Other text after it, a second call with parameters (even the same one again),
  a value without its closing tag, or a call without any closing tag that leaves out a parameter makes the reply an error.
- At the token limit, Connect returns `finish_reason: "length"` even for required calls. It keeps the
  preceding text and omits the unfinished call. Retry with more room. Otherwise, missing required calls,
  malformed groups and disallowed multiple calls produce an error after one correction attempt. Never execute reply text.
- With `stream: true` and functions enabled, Connect buffers the reply until it can distinguish a complete
  call from text. It goes on sending the comment (`: waiting`) about once a second until then, including before
  the first token. Ignore comments. A failed write stops generation for that request. Read
  every entry in `delta.tool_calls` by index, then the finish reason and `[DONE]`. Ordinary chat still streams incrementally.
- Tool definitions share the configured context. Connect reserves space for the requested answer and
  fits recent whole turns. If the estimated system prompt, definitions and latest turn are too large,
  reduce the tool list, result size or requested reply length. A missing or unmatched result ID gets HTTP 400.
- The model reads each function as a short list of its parameters where that says everything: plain types, descriptions,
  defaults, allowed values, simple lists. A function with limits, formats, nested objects or other JSON Schema rules is sent
  as its own JSON. Connect doesn't check such rules, so check the values yourself. If all this doesn't fit next to the
  latest turn, functions are shortened to one line each where possible: parameter descriptions, limits and formats are left out, and a
  function's description is cut at 100 characters.

### Many functions: `tool_mode: "select"`

Reading long function schemas is most of the work on a phone. With `"tool_mode": "select"` the model first reads a
short list, one line per function, and writes one line back: `set_timer {"minutes": 12}`, a name alone, or `skip`.
Connect checks the values against the schema. If one is missing or wrong, it asks the model once more for the values
alone, with that function's whole schema, and checks them the same way. Jensen Loke proposed
this mode for Connect and measured choosing one of 20 phone tools this way against native calls in
[omp-mobile](https://github.com/jensenloke/omp-mobile). Try both modes with your own functions.

**A small test, outside the app:** two sets of 12 questions, each with its own list of 20 functions, asked once with our
development engine on a Galaxy S24 Ultra. The public engine doesn't run on that phone in the same way yet, so don't expect
these numbers from the app.

- 22 of the 24 answers were usable as the test ran. It is 23 of 24 after a change to how Connect reads replies, which was
  made because of one of these answers.
- None of the 24 needed the second reply. In a separate run, six second questions for the values alone gave 4 usable
  answers.
- Times for reading and writing, without loading the model:

  | | Nothing in memory | List in memory |
  | --- | --- | --- |
  | One-line choice | about 100 seconds | usually 8 to 15 seconds, the longest 25 |
  | Ordinary call, first set only | about 3 minutes | 23 to 41 seconds |
  | Second reply for the values | 20 to 50 seconds | never in memory |

  So most of the gain comes from having the list in memory, which helps ordinary calls too.

"In memory" needs an engine that keeps the start of a prompt as read, so that only the new question is read next time.
Vernon Stinebaker proposed that ([TensorFold pull request 7](https://github.com/ThinkOffApp/TensorFold/pull/7)). The
engine in this app keeps two such starts when it is asked to (`TF_VK_PREFIX_SAVE`), each about 65 MB plus 22 KB a token.
The app asks for it in debuggable builds only for now, with Qwen4 and where memory allows, until it has been measured on
more phones. On nubia and ZTE phones it never asks for it.

```bash
curl http://127.0.0.1:8765/v1/chat/completions \
  -H "Authorization: Bearer $KEY" -H "Content-Type: application/json" \
  -d '{
    "tool_mode": "select",
    "messages": [{"role": "user", "content": "How full is the battery?"}],
    "tools": [
      {"type": "function", "function": {"name": "battery", "description": "Charge, power and temperature now"}},
      {"type": "function", "function": {"name": "find_file", "description": "Find a file by name",
        "parameters": {"type": "object", "properties": {"name": {"type": "string"}}, "required": ["name"]}}}
    ]
  }'
```

- **A function was chosen:** the same answer as without `tool_mode`, with `finish_reason: "tool_calls"`. A function
  without parameters gets the arguments `"{}"` and no second reply.
- Values are taken from the one line only if the list could show the whole schema: `string`, `integer`, `number` and
  `boolean` parameters with at most a `description` and an `enum`, together not much longer than two lines. Functions
  with other parameters, and a name without the values it may have, always get the second reply.
- **None fits:** `finish_reason: "stop"`, empty content, and `"tool_selection": "skip"` at the top level of the answer
  (with `stream: true`, of the last chunk). For an answer in words, send the messages again without `tools`.
- `"tool_mode": "call"` is the default and works as described above. Any other value gets `400`.
- `tool_choice: "required"` leaves `skip` out. A named function is asked for at once, with its schema, without
  choosing. Except with `required`, a function can't itself be named `skip`.
- After a tool result, selection still only selects: the model names another function or skips, and never answers in
  words. To let it answer from the result, send the messages without `tools`.
- The model may write at most 96 tokens to choose, or `max_tokens` if that is less. `max_tokens` covers both replies, and
  `usage.completion_tokens` counts both. If they run out in either reply, the content is empty, with
  `finish_reason: "length"`: values that were cut are never shown as text.
- A reply that is neither one declared name nor `skip` gives an error (`500`). So does a name or values after words that
  refuse or announce an example ("I can't do that. Example: ..."), and most other words with "no" or "not" in them count
  as a refusal. The exception is a second reply that only says an optional value wasn't given.
- A request keeps its place in the queue between its two replies: the user's own chat can go first, other callers can't.
- Send the functions in the same order each time. The list comes right after your own system message and stays the
  same from one request to the next, so a saved start can be used again. Two starts are kept, the ones used last.

#### Trying it on your phone

For testers with a computer and `adb`. This works only in a debuggable build, such as the one from
`./gradlew assembleGithubDebug`. It is signed with your computer's debug key, so Android doesn't install it over the
release APK, and removing that app also removes its downloaded model.

1. Open the app and let its GPU check finish with Qwen4.
2. Ask two different questions with `"tool_mode": "select"` and the same `tools`, then look at the engine's own log:

   ```bash
   adb shell "run-as com.thinkoff.tensorfold grep -aE 'VK_CHAT_PROFILE|VK_CHAT_ERROR' cache/engine-stderr.log"
   ```

   It has one `VK_CHAT_PROFILE` line for each reply since the app started. `prefix_reused=0` means that the whole prompt
   was read, as expected for the first question. A number there is how many tokens were not read again. `prefill_ms` is
   the time to read the prompt.
3. Ask the same questions with the saved start off and compare the answers as well as the times. Write the file
   `engine.env` into the app's private folder, and remove it afterwards:

   ```bash
   adb shell "run-as com.thinkoff.tensorfold sh -c 'echo TF_VK_PREFIX_SAVE=0 > files/engine.env'"
   adb shell run-as com.thinkoff.tensorfold rm files/engine.env
   ```

   The file is read again before each question, so the app needn't be restarted.

`engine.env` takes one `TF_VK_NAME=value` a line, and `#` starts a comment. Values are up to 64 letters, digits, dots,
hyphens and underscores. Lines in another form are left out, and so are `TF_VK_CHAT_MAX_TOKENS` and `TF_VK_MAX_CTX`, by
which Connect tells whether a reply was cut: only what the log shows was set.
The engine's switches are in its
[README](https://github.com/ThinkOffApp/TensorFold/blob/android-0.6/vulkan_m1/README.md#environment-variables).

Run `python3 scripts/test-connect-tools.py BASE MODEL --multi` with `OPENAI_API_KEY` set to test streamed calls and reversed results. Use a trusted base URL ending in `/v1`.

**Limits**

| | Android | iPhone |
| --- | --- | --- |
| Port | `8765` | `8080` |
| `max_tokens` | up to 16,384 by default, subject to the model and Coder reply limits | default 768, at most 2048 |
| Long conversations | Qwen4 shares up to 65,536 tokens across prompt and reply. Older turns drop out first | each request is answered as a fresh conversation, with the earlier turns quoted |
| Images | not yet (`400`) | not yet (`400`) |
| `temperature` | accepted, not used yet | used |

**Errors**

| Code | Meaning | What to do |
| --- | --- | --- |
| `401` | No key, a wrong key, or the user removed this app's access | Ask for access again, or copy the current server key |
| `503` busy | The queue is full (8 waiting Connect calls), or the phone is too hot. A stream that already waited gets this as an error event | Retry in a moment |
| `503` not ready | The model isn't downloaded or loaded yet | Open LocalFrontier |
| `400` | Bad request body | The message says why |

With `"stream": true`, an error after the stream has started arrives as an error event followed by `data: [DONE]`.

## Privacy

- **Connect** listens on `127.0.0.1`: only apps on the same phone can reach it.
- **Server mode** answers only devices on the same Wi-Fi that send its key, and never mobile data or the internet.
- Each app has its own key. Removing one app's access doesn't touch the others.
- Questions sent through the API aren't saved in the user's chats, and the phone tools (calendar, timers, notes) are
  not available to API callers.
- No internet connection is needed or used once the model is downloaded.

## For phone makers

LocalFrontier with TensorFold Connect can ship preinstalled, so every app on the phone gets a private, on-device
model behind one permission prompt. Talk to us: info@thinkoff.io

## Licence

The documentation and examples in this folder are MIT-licensed ([LICENSE](LICENSE)). LocalFrontier and the
TensorFold engine have their own licences; see the [Licences](../README.md#licences) section of this repository.
