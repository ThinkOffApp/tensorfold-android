# Chat tools framework

One parse path (`AgentTools.parse`), several **families** that each own how tools are described and run. **Phone access** (`PhoneControl`) is the pattern to copy for new integrated capabilities.

## Families

| Family | Tell the model | Run |
|--------|----------------|-----|
| Built-in | `AgentTools.systemBlock` | `AgentTools.run` |
| Phone access | `PhoneControl.toolLines()` | `PhoneControl.run` + accessibility (`control` flavor; `nocontrol` stub elsewhere) |
| Gmail, Calendar, … | `*Core.TOOL_LINES` when connected | `*Tools.run` |
| MCP | `McpSettings.prompt` + engine `lab_tools` | `McpLink.invoke` |

Built-ins and connectors use **short prose** in the system message (prefill cost). MCP also sets **`lab_tools`** on the system JSON. Phone tools never use `lab_tools` in normal chat—they follow the same prose + parse path as timers.

## Extend like phone control

1. **`toolLines()`** — compact `name: args` lines appended via `ChatActivity.agentToolsBlock()` → `AgentTools.systemBlock(…, phoneLines, …)`.
2. **`handles(name)`** — register in `ChatActivity.generate` next to `PhoneControl.handles`.
3. **`run(…)`** — return `AgentTools.Result` or open a loop (phone).
4. **Flavor** — real implementation in `src/control` or `src/github`; stub in `src/nocontrol` if Play must not ship it.

## MCP (integrated remote tools)

- **`local://`** — Chaquopy (`local_mcp.py`): one tool per chat, `mcp_remote` + `McpSettings.promptSingleTool`.
- **HTTP** — zword / host servers: all tools in `lab_tools`, `McpSettings.promptFullServer`, calls use real tool names (`McpSettings.localLink` is false).

Discovery and routing: `McpSettings.matchesToolCall`, `operationForCall`, `labTools`.

## Local dev

`docs/local-dev-mcp.md` and code-bootstraps `docs/android-local-dev-stack.md` (adb `input text`: `%s` for spaces, not `%20`).