# Chat tools framework

One parse path (`AgentTools.parse`), several **families** that each own how tools are described and run. **Phone access** (`PhoneControl`) is the pattern to copy for new integrated capabilities.

## Families

| Family | Tell the model | Run |
|--------|----------------|-----|
| Built-in | `AgentTools.systemBlock` | `AgentTools.run` |
| Phone access | `PhoneControl.toolLines()` | `PhoneControl.run` + accessibility (lab `github` and `control`; Play keeps the `nocontrol` stub) |
| Gmail, Calendar, … | `*Core.TOOL_LINES` when connected | `*Tools.run` |
| MCP | `McpSettings.prompt` + engine `lab_tools` | `McpLink.invoke` |

Built-ins and connectors use **short prose** in the system message (prefill cost). MCP also sets **`lab_tools`** on the system JSON. Phone tools never use `lab_tools` in normal chat—they follow the same prose + parse path as timers.

## Extend like phone control

1. **`toolLines()`** — compact `name: args` lines appended via `ChatActivity.agentToolsBlock()` → `AgentTools.systemBlock(…, phoneLines, …)`.
2. **`handles(name)`** — register in `ChatActivity.generate` next to `PhoneControl.handles`.
3. **`run(…)`** — return `AgentTools.Result` or open a loop (phone).
4. **Flavor** — real implementation in `src/phonecontrol` for the lab GitHub build; stub in `src/nocontrol` so Play does not ship the accessibility service.

## MCP (integrated remote tools)

- **stdio `python local_mcp.py`** or **`python newtermux_mcp.py`** (in-process Chaquopy): one tool per chat; the model calls that tool's **real name** (`get_current_time`, `execute`, …) via `McpSettings.promptFullServer`. NewTermux `execute` stays off until **Set up NewTermux** turns its permissions on.
- **HTTP** — zword, host servers, and the NewTermux phone servers (`mcp-socket`, `adbmcp`, `termux-mcp`): one selected tool in `lab_tools`, `McpSettings.promptFullServer`, calls use that tool's real name (`McpSettings.localLink` is false).
- When MCP is enabled, `McpSettings.prompt` names the selected server and the one enabled tool. The addendum describes that server only: `local_mcp.py`, NewTermux `execute`, mcp-socket, adbmcp, termux-mcp, zword, or a server the user added. It does not tell the model the rest of the suite is available. Built-in chats keep the closed `AgentTools.systemBlock` list.

Discovery and routing: `McpSettings.matchesToolCall`, `operationForCall`, `labTools`.

Each unapproved call uses one `McpApproval` prompt: the in-chat card, background notification, and cooldown confirm share the same renderer. Tool names, server labels, and arguments are sanitized for display (controls, bidi overrides, length). Grants still use the raw server and tool identity.

## Local dev

`docs/local-dev-mcp.md` and code-bootstraps `docs/android-local-dev-stack.md` (adb `input text`: `%s` for spaces, not `%20`).