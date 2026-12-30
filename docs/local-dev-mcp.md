# Local MCP servers and development tools

## On-device MCP (in the lab app)

Follow the [NewTermux setup guide](../s26/BETA35.md#in-app) to install and start local services. The built-in provider runs in the app. The other four run in NewTermux and listen on `127.0.0.1` at the ports below. Each HTTP endpoint uses the path `/mcp`.

| Namespace prefix | Name | Description | Port | Observed tools |
|---|---|---|---:|---:|
| `localfrontier__` | LocalFrontier Emmanuel Edition | App status, diagnostics and discovery | — | 6 |
| `socket__` | [cinit/mcp-socket](https://github.com/cinit/mcp-socket) | TCP connections, including persistent sessions | 8766 | 10 |
| `adbmcp__` | [yhuangsh/adbmcp](https://github.com/yhuangsh/adbmcp) | Devices listed by ADB inside NewTermux | 8767 | 37 |
| `termux__` | [termuxgpt/termux-mcp](https://github.com/termuxgpt/termux-mcp) | Termux APIs | 8768 | 84 |
| `zword__` | [brianreborn/zword](https://github.com/brianreborn/zword) | Documents and binaries in the import folder | 8769 | 171 |

These example counts came from device probes with mcp-socket `2199886`, adbmcp `0.8.0`, termux-mcp `0.15.0` and zword `30b3688`. The app remembers distinct tool names seen for each provider, including tools later disabled or denied. A question mark means no list has arrived. Zero means the recorded list was empty.

### Recover an adbmcp connection

Open **Settings → Phone tools → MCP servers → Local MCP servers and setup → Pair this phone with adbmcp**. Tap **Open Developer options** to bring Android Developer options up beside LocalFrontier when split-screen is supported. Turn on Wireless debugging and choose **Pair device with pairing code**. Enter its pairing port and six-digit code, plus the separate port shown on the Wireless debugging screen, then tap **Pair and start**. LocalFrontier runs `adb pair`, connects to the phone, verifies that ADB reports it as `device`, starts adbmcp, and registers the provider. Android still requires the user to enable Wireless debugging and approve the pairing code; the code is not saved.

Connection help stays available after a restart. The last startup failure stays in memory until the app process exits. Copy command copies only the connection command.

### Find a tool

Chat lists discovery functions and registered providers with full discovery schemas. Coder uses a compact registry table with argument names and marks optional fields with `?`. Discovery returns the full `input_schema` for each matching tool.

| Qualified name | Unqualified name | Example arguments | Result |
|---|---|---|---|
| `localfrontier__list_tool_providers` | `list_tool_providers` | `{}` | Registered providers, including excluded providers |
| `localfrontier__list_tools` | `list_tools` | `{"name":"adbmcp"}` | Available tools for one provider. Use `{}` for all providers. |
| `localfrontier__search_tools` | `search_tools` | `{"name":"*__list_devices"}` | Available tools matching the name pattern |

For `list_tool_providers` and `list_tools`, `name` optionally filters by provider name or namespace. Forms such as `adbmcp`, `adbmcp__`, `adbmcp__*` and `adbmcp*` select the same provider. Omit `name` or pass `{}` to list all providers or tools.

For `search_tools`, `name` optionally matches a tool's unqualified name, qualified name, provider name or namespace. A bare `foo`, `*foo`, `__foo` and `*__foo` can all find a tool named `foo`. `description` optionally matches the published description. Patterns ignore case; `*` matches any text and `?` matches one character. If both filters are supplied, both must match.

Discovery supports the `*` and `?` subset of [POSIX fnmatch](https://pubs.opengroup.org/onlinepubs/9799919799/functions/fnmatch.html). Brackets and backslashes are literal. LocalFrontier adds case-insensitive matching and `|` for alternatives. The filter `*termux*|zword|a??` matches names containing termux, exactly zword, or a followed by two characters. File globs have separate rules.

All three discovery calls accept optional `examples` (boolean, default `false`). Set it to `true` for sample arguments where available. `list_servers` remains an alias for `list_tool_providers`. For tool listings, each row then includes an array of example argument objects, empty when unavailable. Provider listings include a top-level example filter.

The discovery schemas include every accepted field and reject undeclared fields. `name` and `description` are optional strings. `examples` is an optional boolean that defaults to `false`. Only `search_tools` accepts `description`; provider and tool listing accept `name` and `examples`. The system prompt prints the live JSON Schema, including the field descriptions and `additionalProperties: false`, so its argument documentation follows the registered tool definitions.

### Android downloads in NewTermux

Use `termux__download` to queue a download with Android. For a file the agent must read or compile in a particular directory, use `curl -fL` through an approved shell command and choose a writable NewTermux path. Shell downloads work without the companion.

1. Open **Settings → Phone tools → MCP servers → Local MCP servers and setup**. Complete NewTermux setup and install the local servers if needed.
2. Tap **Install Termux:API for NewTermux**. If Android opens **Install unknown apps**, allow LocalFrontier, go back and tap the button again.
3. LocalFrontier checks for `termux-download` and installs the `termux-api` package if missing. It downloads the [official v0.54.1 GitHub APK](https://github.com/termux/termux-api/releases/tag/v0.54.1) and checks its pinned SHA-256. Existing users can run this step without reinstalling the servers.
4. Confirm **Termux:API → Install → Done** in Android. Enable **termux-mcp** in LocalFrontier.

[NewTermux](https://github.com/The412Banner/NewTermux#installation) uses `com.termux`. The [companion must use the same signing key](https://github.com/termux/termux-api). This installer targets the GitHub builds. If Android reports a signature conflict, check the source of both apps before changing either installation.

Call `search_tools` with `{"name":"termux__download"}`. Only `url` is required. The optional strings `title` and `description` describe the notification. Neither specifies a destination.

```json
{"url":"https://raw.githubusercontent.com/brianreborn/tensorfold-android/main/README.md","title":"LocalFrontier README"}
```

**Download started** means the request was queued. Check Android’s completion status separately. For a coding task, verify that the agent can open the saved file before relying on it.

### Manage tool providers

Each operation needs a separate approval, even with Allow all. Send one change at a time. Names are unique across managed registrations, use 1–32 ASCII letters or digits and ignore case. Built-in and configured namespaces are reserved.

| Operation | Arguments |
|---|---|
| `register_tool_provider` | Required `name` and HTTP(S) `url`. Optional `scope` defaults to `chat` and also accepts `persistent`. Optional boolean `enabled` defaults to false. |
| `update_tool_provider` | Required current `name`. Optional `new_name`, `url`, `scope` and `enabled` replace only the supplied fields. |
| `enable_tool_provider` | `name` connects and refreshes the tool list. A failed check leaves the registration disabled. |
| `disable_tool_provider` | `name` hides the tools and keeps the registration. |
| `unregister_tool_provider` | `name` removes the managed registration. |

Use an already running endpoint without credentials, query or fragment. Changes return `name`, `registered`, `enabled` and an optional `error`. Export includes chat provider names and URLs. Import asks separately for each and saves approved entries disabled in the new chat. Persistent registrations stay on the original installation.

For example, use `search_tools({"name":"read_file"})` to inspect the arguments. Then call the returned `full_name` to read the file. In **+ → Browse tools**, plain text matches part of a name, provider or description. Use `*read*` or `zword__*` for explicit patterns. Opening a result shows its details without running it.

Chat validates a whole group before dispatch. Group independent lookups together, or group independent actions such as two file reads. Send working-directory changes alone. Wait for a result before requesting an action that depends on it. Mixed discovery and action groups, malformed calls and groups exceeding the remaining allowance are rejected before execution.

Each turn has one expandable tool widget. It shows completed calls over requested calls, starting at `0/1` for a single call. Expand it to inspect arguments and results in request order. Errors count as returned results. Skipped calls stay visible without advancing the counter. Local calls run in sequence with separate permission checks. Each completed call is saved with its own ID in one assistant turn. The model resumes once after the last result. Denial, cancellation or a provider exception stops the group and marks remaining rows skipped. Earlier completed actions remain in effect. [Connect clients](../connect/README.md#client-functions-on-android) choose how to schedule their own tools.

When a lookup needs approval, the chat waits for a decision. The [reply smoke test](a57-validation.md#device-coverage) checks for the approval buttons and leaves the decision to the operator.

Thinking text that says “I will call …” is only model narration. A tool runs only when the response contains a parsed tool-call block. The chat keeps thinking separate from the answer and does not treat hypothetical tool names in thinking as calls.

During streaming, **↓** / **⏸** in the status row controls whether new output moves the chat. Scrolling upward pauses; tap **⏸** or return to the bottom to resume. Jump to top is in the chat menu. Assistant text is selectable while it streams, and tool details can be copied in either pretty or raw view.

Call the returned `full_name` with the arguments described by `input_schema`. Use `bare_name` only when it is globally unique. The prompt shows `—` for an ambiguous name and `?` when discovery is incomplete. Repeat discovery if the catalog changes. See [how chat routes tools](chat-tools-framework.md).

### Check the catalog from ADB

```sh
adb shell am start -a com.thinkoff.tensorfold.MCP_SUITE_PROBE -n com.thinkoff.tensorfold.lab/com.thinkoff.tensorfold.ChatActivity
adb shell run-as com.thinkoff.tensorfold.lab cat cache/mcp-suite-probe.json
```

Wait for the probe to finish before reading its report. For custom providers, use `command` and `args` for stdio or `url` for HTTP. The bootstrap script accepts `mcpServers` and VS Code’s `servers` format. The app uses `newtermux_mcp.py` internally to start and check services. Register only the Termux provider shown above for Termux APIs.

## Coding projects

Open **+ → Working directory** in a lab chat. Complete NewTermux setup if prompted. NewTermux needs Python, the command permission and external apps enabled. Choose an existing project such as `~/projects/demo`, or choose **Create and open**. The selected directory is the project root. Use **Working directory** again to move within it. Close the project before choosing a different root.

Use **Reference file** for a filename fragment or glob, **Search project files** for literal text, or type `@` and part of a filename in the composer. Literal filename queries rank exact basenames before prefixes and substrings across the search tree, before limiting results. In `file_glob_search`, use `query` for these case-insensitive matches and `include` for a case-sensitive glob. Reference results are grouped under their full parent directory; files in the current directory appear below a distinct working-directory line. Long paths and descriptions wrap onto additional lines. Choosing a result inserts a quoted absolute path. File contents stay on disk until read. **Browse tools** shows the active names, arguments and approvals. **Chat configuration** shows the effective limits. **System instructions** includes the project information sent to the model.

The saved chat retains the root and current directory. Directory rules last only while this chat stays open. Switching chats or restarting the app clears them. Imported archives require a new root selection. Previous paths, arguments and file contents can remain in an exported transcript.

### Command environment

Use **+ → Command environment** to add trusted directories such as `~/.local/bin` or `~/bin`, one per line. They precede the inherited PATH for project shell commands on this device. A command can supply its own `env.PATH`. The shell runs noninteractively. Use `get_info` for a shortlist of programs found before any wrapper runs. Check an individual executable with `command -v` in the project shell.

Check `get_info` before installing packages. `commands_on_path` and `commands_missing` describe a fixed list of executables before the wrapper runs. A missing command may exist outside PATH. `android_platforms` lists numeric SDK platforms with an `android.jar`. An empty list means the worker found no such platform in the selected SDK.

Project commands preserve the existing environment. With a NewTermux prefix, the worker adds missing package and system binary directories. It can infer `JAVA_HOME` from a packaged `javac` linked into a JDK with a release file. It checks `ANDROID_HOME`, then `ANDROID_SDK_ROOT`, then `~/Android/Sdk` and `$PREFIX/share/android-sdk`. Existing platform-tools and latest command-line tools directories go at the end of PATH. For nonstandard layouts, set the variables in your wrapper. Only use binaries built for the phone's architecture.

The shared `termux__run` service starts with `$PREFIX/bin:/system/bin` and skips login profiles. Project PATH choices and wrappers apply to `exec_shell_command` only. Restart the local provider to pick up launcher changes. A Gradle wrapper can supply Gradle, but Android builds still need a suitable JDK, SDK platform and compatible build tools.

**Install sample** creates [localfrontier-command-wrapper](../app/src/main/assets/coding/localfrontier-command-wrapper) under `~/.local/bin` without overwriting an existing file. Review it in NewTermux and add any required exports, then enable the wrapper and save. It receives the shell, `-c` and the command as separate arguments. Keep `exec "$@"` intact. Avoid printing startup messages or changing directories. An enabled but missing wrapper stops execution. Disable it and clear the path list to restore defaults. File operations and worker startup use the original environment.

### Project approvals

Pending tool approvals stay at the bottom of the chat pane even when follow is paused. Choose an action or stop the turn. Connect clients such as Hermes handle their own tools outside Android chat.

With both matching debug APKs installed, run `sh scripts/test-tool-approvals.sh ADB_SERIAL` to check one-time decisions, adbmcp help and command rules. The separate opt-in LiveIssueSmokeTest waits three seconds before choosing **Allow once**. Set `-e approvalMs 5000` for a longer observation window.

The project uses the registered LocalFrontier provider and the chat's Tools switch. Its file operations resolve relative paths against the chat directory. A resolved path outside the project fails. An existing MCP auto-approval never authorizes a project operation.

- **Allow once** covers the displayed request. **Directory rule** allows the same operation under a chosen directory. Both the project and the grant record the directory's filesystem identity. Replacing that directory invalidates the grant.
- File patterns are case-sensitive. `**` covers the entire subtree, `*.kt` matches a basename at any depth and `src/**/*.kt` covers Kotlin files under `src`. Moves, copies, batches and patches check every operand. Tree searches and directory changes cover whole subtrees. Revoke an entry under **+ → Project permissions**.
- **Always allow** and **Always deny** apply to one project tool until you leave the chat or close the project. A tool decision takes precedence over directory rules. Shell commands ask each time by default. A shell runs with NewTermux's access, including outside the project.
- **Always allow → Always allow this tool in this chat** opens a command pattern for the project shell and recognized MCP command tools. Provider-wide approvals do not cover these calls. A project rule expires when you switch projects or change the command environment. Revoke any command rule under **+ → Project permissions**.
- Match the whole command, including the executable, flags and argument count. One `*` per argument matches part of a single word, case sensitively. For example, `git diff src/*.java` matches `git diff src/App.java`. The wildcard cannot span directories or match options. Other arguments such as the working directory and timeout must stay the same. Requests using shell operators, quoting, input or environment overrides require separate review. A pattern can still run untrusted scripts or access sensitive data.
- Leave the pattern empty to allow **any command** through this tool in this chat. The first unrestricted grant in each open chat requires an explicit warning confirmation. Choosing **Cancel** leaves the original request pending. Command grants do not transfer to other chats or archives.

### Coding API

Coder starts with three discovery schemas. With a project open, it lists all available coding tools by short name. Prefix each name with `localfrontier__` when calling it. Use `search_tools` to look up unfamiliar arguments. Connect clients execute their own tools. The table shows examples.

| Tool | Example arguments | Behavior |
|---|---|---|
| `get_info` | `{}` | Provider, root, current directory, shell and capabilities |
| `set_working_directory` | `{"path":"lib"}` | Updates only this chat after a successful response |
| `file_glob_search` | `{"include":"**/*.py","limit":40}` | Find files, directories or both |
| `grep_search` | `{"pattern":"total(","literal":true,"context_lines":2}` | Search text by regex or literal, with optional context, counts or filenames |
| `read_file` | `{"path":"price.py","start_line":1,"end_line":80}` | Inclusive 1-based lines, version, encoding, indentation and line endings |
| `write_file` | `{"path":"notes.txt","content":"Done\n","create_only":true}` | Create parents and publish a complete file |
| `edit_file` | `{"path":"price.py","edits":[{"old_text":"sum(items)-1","new_text":"sum(items)"}],"dry_run":true}` | Check every replacement against the original. Each match must be unique and edits cannot overlap |
| `exec_shell_command` | `{"command":"python -m unittest","cwd":"..","timeout":90}` | Temporary working directory, separate output streams, exit status and elapsed milliseconds |

Discover `get_file_info`, `read_multiple_files`, `directory_tree`, `create_directory`, `append_file`, `copy_file`, `move_file` and `apply_patch` as needed. The [input definitions](../app/src/main/assets/coding/tools.json) include every option. A unified diff can create or edit text files. All hunks are checked before writing. Each file publishes atomically. A failure during a multi-file publish can leave earlier files changed.

Standard line handling accepts CR, LF and CRLF. Set `line_mode` to `unicode` for VT, FF, NEL, LS and PS as well. Edits preserve untouched line endings, the byte order mark and file permissions. New files default to UTF-8 and LF with basic local EditorConfig charset and line-ending support and Git attribute `eol` rules. Use `expected_version` from a read to reject stale edits. Search skips hidden paths and common local `.gitignore` patterns by default. Use `next_offset` or `next_line` for truncated results.

Text operations are limited to 8 MiB per file. Shell timeouts default to 60 seconds and can reach 600. Output is bounded by the chat budget and the bridge limit. Failures have `ok:false` with an error code, message and hint. Check for partial changes after timeouts or command failures.

### Repeat the device test

Run `sh scripts/test-coding-project.sh SERIAL 3` on an unlocked test phone with the lab app and NewTermux already configured. The runner installs a debug build in place, exercises the packaged tools through scripted model frames, and checks the composer and permission UI through accessibility. Each round uses a fresh temporary project. Use `continuous` in place of the round count for a soak test. Create `stop` in the printed log directory to finish after the current round and restore display settings. This checks tool handling independently of inference. Run a separate generated coding task to measure a model's ability to choose and use tools.

## Host tools

An IDE can launch adbmcp over stdio and connect to zword over HTTP. The host has its own ADB device list. Pairing a phone with the host does not pair it with NewTermux.

For the optional host installer, see `scripts/android-local-dev-installer.sh` in `brianreborn/code-bootstraps-llama.cpp` and `docs/local-dev-zword-adbmcp.md` in `brianreborn/familia`.

## Environment

```sh
export ADB_PATH="${ADB_PATH:-$HOME/Android/Sdk/platform-tools/adb}"
export ADBMCP_ALLOWED_DEVICES="SERIAL"   # recommended: from `adb devices -l`
```

Install Node.js 20 or later and Android SDK Platform Tools on the host. Replace `SERIAL` with a device from `adb devices -l`.

## Grok Build / Cursor (example)

```json
{
  "mcpServers": {
    "adb": {
      "command": "npx",
      "args": ["-y", "@yhuangsh/adbmcp@0.8.0"],
      "env": {
        "ADB_PATH": "/path/to/Android/Sdk/platform-tools/adb",
        "ADBMCP_ALLOWED_DEVICES": "SERIAL"
      }
    }
  }
}
```

Use an absolute `ADB_PATH`. Set `ADBMCP_ALLOWED_DEVICES` to your phone serial when more than one device can attach.

## Run zword on the host

```sh
cd ~/workspace/zword
./target/release/zword-mcp --listen 127.0.0.1:8769 \
  --store /path/to/store --import-root /path/to/samples \
  --cors-origin http://127.0.0.1:8769
```

Configure zword as a separate HTTP server in your IDE or **llama-ui** using its URL and bearer token. llama-ui on port **3000** needs matching zword `--cors-origin` (see code-bootstraps `docs/zword-cors-agents.md`) or use llama-server **MCP cors-proxy**. Do not fold zword into the adb stdio server.

The installer’s **restricted** profile allows `run-as` for the debug app’s cache. Setting `ADBMCP_PROFILE=dev-full` removes the command prefix restrictions. For on-device editing, see `docs/vscodroid-copilot-harness.md` in the code-bootstraps repository.

## Verify the host installation

On the host with a device serial:

```sh
export ADBMCP_ALLOWED_DEVICES=SERIAL
sh ~/workspace/code-bootstraps-llama.cpp-v1.0.0/scripts/mcp-stack-verify.sh --skip-ui
```

- **adbmcp**: `adbmcp-android-dev-validate.sh` (shell prefixes, `run-as`).
- **stdio python**: `tensorfold-local-mcp-probe.sh` — `adb` `MCP_PROBE` → `cache/mcp-probe.json` (no Rooms / + New UI).
- **zword**: `zword-adb-reverse-verify.sh` — host listener + `adb reverse` when device has `curl`.

Full chat UI path: `mcp-stack-verify.sh` without `--skip-ui` (taps **+ New**, not ‹ Rooms).

For device tests, use the [accessibility harness](../README.md#device-tests). To send a prompt from ADB, use the [plain-text intent](../s26/BETA35.md#what-to-check). If you use `adb shell input text`, encode spaces as `%s`. Android inserts `%20` literally.

## Distinguish a failed lookup from an empty match

When a provider fails to load, discovery returns the available tools alongside `"incomplete": true` and an `errors` object keyed by namespace prefix or `catalog`. Check that provider before concluding a tool is missing. Use qualified names while the catalog is incomplete. A successful search with no matches returns an empty `tools` array without this warning.

An MCP execution error appears in the tool result. Transport failures stop the turn and report the exception type. The app omits raw connection exceptions because they can contain credentials. A non-text result without structured data displays an explanation.

### Live Coder edit check

On a configured Qwen4 Coder lab phone with NewTermux and both debug APKs installed, start with an idle chat and empty composer. This opt-in test opens a fresh chat, temporarily selects Low effort and creates a disposable project. Leave the screen unlocked and idle during the test. It approves local discovery and single-file reads and edits once per request.

```sh
adb shell am instrument -w -r -e liveEdit true \
  -e class com.thinkoff.tensorfold.ChatAccessibilityTest#liveCoderEditsSingleFile \
  com.thinkoff.tensorfold.lab.test/androidx.test.runner.AndroidJUnitRunner
```

Follow `adb logcat -s LiveCoderEdit:I` for requests and dispatched names. The test checks that the initial prompt omits the edit schema, that the model calls the project edit tool and that the resulting file matches exactly.
