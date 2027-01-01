# Prompt templates and full system prompt

The **System prompt** control has two different jobs: show the prompt text used by a chat, and edit a reusable Chat or Coder template.

## Review the composed prompt

Open **System prompt** in an empty chat to see the complete prompt assembled for the selected model and mode. The preview includes the selected Chat or Coder template, Chat-only model and personal context, available built-in tool instructions, MCP discovery instructions and provider summary, and the applicable security reminder. A saved chat shows the system message that was sent when that chat began.

The discovery table prints the complete JSON Schema for each discovery tool, including every field, type, optional field, default, and description. Tool declarations and schemas for other MCP tools are passed separately by the model interface; those tools are loaded from the catalog when requested.

## Coder requests over Connect

An explicit `qwen4-coder` request without a `system` or `developer` message gets the built-in Coder instructions. They ask for a brief check of examples, edge cases and code construction before returning code. This check does not execute tests. The endpoint uses the public model name and leaves personal templates, local tools and project details on the phone.

Supply your own system or developer message to replace the default. An empty system message also counts. To send only user messages without the fallback, set `"use_default_system_prompt": false` on each request. The model's own effort header still applies. Look for `"default_system_prompt": "coder_if_missing"` on the Coder entry in `/v1/models`. Chat and older model aliases keep their existing behavior.

Connect adds tool guidance only for callable client functions. Omit `tools`, pass an empty array or set `"tool_choice": "none"` to disable them. Tool instructions written by the client remain part of its messages.

## Edit a template

![The composed system prompt template editor on Android](img/prompt-editor/01-template-editor.png)

Choose **Edit for new chat**. The editor shows the composed prompt for the current model and Chat/Coder mode. Its generated section uses plain text markers:

```text
# BEGIN LOCALFRONTIER-GENERATED PROMPT for Qwen4 · Coder — refreshed for the selected model and Chat/Coder mode
...current built-in and MCP instructions...
# END LOCALFRONTIER-GENERATED PROMPT
```

The app rebuilds this section from current model and tool settings. Put custom instructions before or after the marked section. The **Rebuild generated block** button refreshes it for the selected model and mode. **Use once** and **Save** keep text outside the markers; the generated section is assembled again when a new chat starts. This lets one Chat or Coder template work across models without copying stale tool instructions into saved preferences.

**Open prompt in editor** sends the same marked document to the selected Android or NewTermux editor. On return, import keeps text outside the generated markers and refreshes the current system prompt. The Android editor receives a temporary app-private draft URI. NewTermux edits a temporary file in its granted home folder.

## Install an editor

Under **Default editor**, choose an installed Android editor or open an F-Droid listing for Markor, Simple Text Editor, or Xed-Editor. Install the app through Android, return to LocalFrontier, then select it as the default. Or install Vim, Neovim, or Nano in NewTermux after confirming the package command. NewTermux command access and its home-folder grant must already be configured.
