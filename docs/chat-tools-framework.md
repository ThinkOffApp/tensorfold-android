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

- **All saved MCP servers** expose their enabled operations to local dispatch (`McpSettings.buildSuite`). The initial `lab_tools` contains discovery calls; their results return qualified names, descriptions, and full JSON Schema without injecting every tool schema into the prompt. Call using the exact `provider__tool` name (for example `zword__analyze_function`). A bare tool name is reliable only when unique across all registered providers. ConnectServer applies discovery to caller-declared functions, then returns a real caller tool call with its original name and schema.
- **Runtime discovery:** the MCP catalog can change during a session: tools and servers may be created or registered at runtime, then removed or expire. Treat discovery results as current snapshots; if a listed tool is unavailable, call `list_tools` or `search_tools` again before choosing a replacement.
- Naming rule: trim a standalone `mcp` component separated by `-` or `_`, whether before or after the project name. Keep it when it is part of the actual project name. Mappings: built-in `local_mcp.py` -> `frontier`; `mcp-socket` -> `socket`; `adbmcp` -> `adbmcp`; `termux-mcp` -> `termux`; `zword-mcp` / zword -> `zword`. `newtermux_mcp.py` is an internal bridge and is not a user-facing MCP server. Examples: `frontier__get_current_time`, `adbmcp__list_devices`, `zword__analyze_function`.
- **`McpSettings.prompt`** is the short header addendum only (servers, approval, `lab_tools`). It does **not** repeat the tool catalog; schemas live in `lab_tools` (rendered by the chat template). Use **`McpSettings.promptWithToolIndex`** only for host tests.
- When MCP is active, **`AgentTools.systemBlockOpenMcp`** replaces **`AgentTools.systemBlock`**: it keeps the date line and call format but omits the long built-in tool catalog; MCP names come from `lab_tools`.
- NewTermux `execute` and local HTTP servers stay off until **Set up NewTermux** / **Local MCP servers** are configured.

Discovery and routing: `McpSettings.matchesToolCall`, `resolveBinding`, and `McpSuiteBridge`. `list_tools` accepts an optional configured MCP name. `search_tools` accepts optional `name` and `description` glob patterns; matching is case-insensitive and both filters apply when supplied.

MCP server names are user-assigned, unique ignoring case, and limited to ASCII letters and digits. Existing unnamed servers receive stable, unique suggestions from their server type or URL, which can be changed from the server action menu.

Each unapproved call uses one `ToolApproval` prompt: the in-chat card, background notification, and cooldown confirm share the same renderer. Tool names, server labels, and arguments are sanitized for display (controls, bidi overrides, length). Grants still use the raw server and tool identity.

## Local dev

`docs/local-dev-mcp.md` and code-bootstraps `docs/android-local-dev-stack.md` (adb `input text`: `%s` for spaces, not `%20`).
