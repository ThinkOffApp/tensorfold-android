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

- **All saved MCP servers** expose **all tools** in the runtime suite by default (`McpSettings.buildSuite`). **Dispatch** uses the full suite (`resolveBinding`). **`lab_tools` on the system JSON** carries only what fits the on-device prompt budget (`McpSettings.planLabTools`, round-robin across servers); extra enabled tools get a **name-only** overflow line on the system message. The user blocks servers or individual tools in **Settings → MCP servers**; **Deny** on an approval card blocks that tool in later chats.
- **`McpSettings.prompt`** is the short header addendum only (servers, approval, `lab_tools`). It does **not** repeat the tool catalog; schemas live in `lab_tools` (rendered by the chat template). Use **`McpSettings.promptWithToolIndex`** only for host tests.
- When MCP is active, **`AgentTools.systemBlockOpenMcp`** replaces **`AgentTools.systemBlock`**: it keeps the date line and call format but omits the long built-in tool catalog; MCP names come from `lab_tools`.
- NewTermux `execute` and phone HTTP servers stay off until **Set up NewTermux** / **Phone MCP servers** are configured.

Discovery and routing: `McpSettings.matchesToolCall`, `operationForCall`, `labTools`, `labToolsFitted`, `planLabTools`. MCP **call names** are always `provider_tool` (e.g. `termux_run`, `adb_shell`); `lab_tools` uses brief `[provider]` descriptions and compact `Args:` hints.

**Late discovery:** `local_describe_mcp_tool` and `local_list_mcp_tools` on `python local_mcp.py` are always fitted first when possible. If a remote tool is omitted from `lab_tools` for budget, the overflow line tells the model to call `local_describe_mcp_tool` with `tool` set to the `provider_tool` name (or unprefixed MCP name). `McpSuiteBridge` reads the live suite and returns the same compact schema used in chat.

Each unapproved call uses one `McpApproval` prompt: the in-chat card, background notification, and cooldown confirm share the same renderer. Tool names, server labels, and arguments are sanitized for display (controls, bidi overrides, length). Grants still use the raw server and tool identity.

## Local dev

`docs/local-dev-mcp.md` and code-bootstraps `docs/android-local-dev-stack.md` (adb `input text`: `%s` for spaces, not `%20`).