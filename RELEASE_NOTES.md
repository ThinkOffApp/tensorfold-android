# LocalFrontier Emmanuel Edition 0.8.0 Beta 2

- Open **Chats → Server mode** while Server mode is enabled to review the last four authenticated chat requests. The read-only viewer shows incoming messages and tool definitions, generation progress, replies, tool calls and errors. It keeps up to 131,072 characters per request and reply in memory, omitting the middle of longer records. Prompts and replies may contain sensitive data. Clear the history in the viewer or turn Server mode off.
- Coder lists short project tool names and loads schemas on demand. Calls still use the portable `localfrontier__` prefix.
- Tool approvals stay visible when following the chat is paused. You can review adbmcp startup errors and recovery commands.
- The phone benchmark scripts add Harbor and Podman preflight checks, explicit reasoning effort, live diagnostics and isolated HumanEval grading. An optional compact Hermes setup tests direct and deferred tool use.

Install **app-github-debug.apk** to update the GitHub lab build. Benchmark tooling is included in the source tree. Extended-timeout diagnostics are excluded from official scores.

---

# LocalFrontier Emmanuel Edition 0.8.0

**Release candidate notes · unpublished** — Android, GitHub lab build. These notes cover the fork since Beta 35 and its integration with LocalFrontier 0.8.0. The [published Beta 35 APK](https://github.com/brianreborn/tensorfold-android/releases/tag/s26-beta35) predates these changes.

**Interim test build** — compiled from `9ea13b5` and installed/launched on the Galaxy S26+. This verifies packaging and startup only. The combined changes have not had a full regression suite or feature acceptance pass. APK SHA-256: `a48069b6e12cff61177fd47a4c32b9d741e6c482eff6612d615144b104802d51`.

## Try the new Qwen4 checkpoints

Choose **Qwen4 SC117 Abliterated v3.5** or **Qwen4 UD v3.5** in the model picker. Each has its own pinned NVFP4 files. Both await phone validation. [Storage requirements and switching instructions](README.md#switch-qwen4-checkpoints)

## Code in a real project

Open **+ → Working directory** and choose a NewTermux project. Reference a file with `@`, inspect the proposed edits, and let the agent run a check in the same directory. Filename results show parent directories. Directory rules can cover a specific operation and an entire pattern such as `src/**/*.kt`. Shell commands have separate approval rules.

The project worker now reports available and missing commands, Android platforms and wrapper readiness through `get_info`. It can detect a packaged JDK and an existing SDK. Add trusted directories under **+ → Command environment** or install and edit the optional wrapper. This setup does not install an Android toolchain. [Project setup and command environment](docs/local-dev-mcp.md#command-environment)

## Control what Qwen4 sees

- Hiding thinking leaves Qwen4 reasoning in history and chat exports. Only retained turns are replayed. Older traces discarded by previous builds cannot be recovered.
- Coder defaults to a 65,536-token window, 16,384 tokens for generation and 48,896 for input. Settings show usable input next to the mode controls. Older 4K and 8K Coder selections fall back to 64K. Saving settings with a smaller model selected no longer overwrites the Coder budget.

- Open **System prompt** to review the composed instructions. Coder omits Chat personalization and instructions supplied by external model lists.
- Select **Edit for new chat** to try instructions once or save separate Chat and Coder defaults. Edit outside the generated markers. Rebuild refreshes the generated section for the selected mode and tool catalog.
- Choose an Android text editor or a NewTermux editor such as Vim or Nano. If an edit is still pending, return to the editor, import the saved draft or discard it. [Prompt guide](docs/prompt-templates.md)
- Choose Off, Low, High or XHigh in the status row. Qwen4 context choices range from 16K to 64K. Thinking shares the reply budget. The thinking limit and repetition guard can interrupt a long trace. Optional continuation retries with thinking disabled. [Open loop-recovery work](https://github.com/brianreborn/tensorfold-android/issues/3)

## Discover and supervise tools

The initial catalog shows providers and the complete arguments for three discovery calls. Use `list_tool_providers` to see registrations, `list_tools` to inspect one provider or all tools, and `search_tools` to narrow the results. Try `{"name":"*download*","examples":true}`. A fully qualified name like `termux__download` identifies a provider. Use a bare name only when unique.

Grouped calls show completion counts. Expand them to inspect arguments and results or choose raw display. Review individual calls and persistent chat rules separately. Registering or changing a provider requires explicit approval. Disabled providers can still appear in the provider list while their tools are unavailable.

**Settings → Phone tools → MCP servers → Local MCP servers and setup** now checks running NewTermux processes when opened. Stopping a managed server checks the recorded process identity and reports failures. Running a server and granting access to its tools are separate actions.

For Android downloads, select **Install Termux:API for NewTermux**. The GitHub build sets up the command package and checks a pinned companion APK before Android asks for confirmation. A queued download still needs a completion check. For a file in a particular project directory, use an approved shell command with an explicit destination. [Download instructions](docs/local-dev-mcp.md#android-downloads-in-newtermux)

## Connect an external coding client

**Connect Chat context** follows Chat by default and offers separate windows based on device RAM. Connect Coder follows the Coder budget. The status row shows active API generation. Connect accepts additional Qwen tool formats and rejects conflicting names or arguments.

Connect exposes an OpenAI-compatible API on port 8765. Inspect the model list for available Chat and Coder choices and their budgets. Each request can select its mode. Client-supplied functions execute in the client. LocalFrontier manages its own chat tools separately. Run ownership separates cancellation between clients. Inference is serialized and simultaneous generation is outside this release.

## Upgrade and recover

- The lab package is `com.thinkoff.tensorfold.lab`. The Play installation has separate data. Back up important conversations before switching installations. [Migration guide](README.md#bring-models-from-upstream)
- Qwen4 installations can share identical shards by hash and size. Confirm migration before moving existing files. Review cleanup estimates and keep files another installation needs. The picker now checks mapped files and separates shared storage from per-model availability. [Device verification is pending](https://github.com/brianreborn/tensorfold-android/issues/35).
- Export a chat ZIP from **Chat details** and import it as a new conversation. Cached Qwen4 context depends on matching model and engine formats. Keep the original until the imported chat has been checked.
- A confirmed user stop or APK update during model startup no longer triggers the load-failure dialog. GPU validation and actual crash reporting remain separate.

## Evidence and remaining work

The S26+ test build passed the scripted Python project repair, including permissions, directory changes and file references, in 31.149 seconds. A separate authenticated Termux MCP call compiled and ran a supplied C program. Android DownloadManager confirmed a GitHub Markdown download. These are infrastructure checks. Model-selected repairs and sustained Hermes runs on two hosts remain release gates.

The native build passed ABI and HMX packaging checks. The Android unit suite passed 200 tests and the host project suite passed seven. The final server-switch change received a separate stop and restart check. External editor round trips, long-context behavior and cached archive replay still need acceptance. [Release tracker](https://github.com/brianreborn/tensorfold-android/issues/6) · [A57 limits](docs/a57-validation.md)

SC117 GGUF execution, advanced concurrent inference, thermal feedback and skills are outside this candidate.

### Performance

On the S26+, **Qwen4 Abliterated** (`qwen4-listed`, NVFP4) answered 19 × 23 correctly without tools. At High effort, the first request after switching took 98.1 seconds to the first streamed callback and 106.6 seconds to completion. The app estimated 1,833 input tokens and reported 36 generated tokens at 4.1 tokens/s. Standard Qwen4 took 98.0 seconds to its first callback in a separate run. One trial each cannot establish the cause. [Latency investigation #36](https://github.com/brianreborn/tensorfold-android/issues/36)

An earlier S26+ listed-Qwen4 coding lookup processed 1,622 prompt tokens at 70.0 tokens/s and generated 179 tokens at 5.05 tokens/s. These figures describe a warm engine on the earlier build. A matched comparison is still required before claiming a speedup for 0.8.0. [Measurement details](README.md#performance-figures)

## Sample chat announcement

Illustrative copy for the S26+ run. Only the arithmetic exchange came from the live chat. The status messages below are proposed app text.

> **LocalFrontier · Model selected**
> Qwen4 Abliterated · NVFP4 · High effort. All 11 weight shards are present. Seven are shared with standard Qwen4. No download was needed.
>
> **LocalFrontier · Ready**
> GPU check passed. Tap **High** to change reasoning effort or **System prompt** to review this chat’s instructions.
>
> **You**
> Without tools, compute 19 times 23. Reply with the integer alone.
>
> **LocalFrontier · 60 seconds elapsed**
> Waiting for the first output. You can stop this request from the composer.
>
> **Qwen4 Abliterated**
> 437
>
> **LocalFrontier · Run details**
> Completed in 106.6 seconds · First streamed output at 98.1 seconds · No tools used.
