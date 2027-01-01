# Chat tools framework

This page is the architecture index for the chat tool system. Detailed
contracts belong in Javadoc beside the implementation and in the focused
operator guides linked below. `AgentTools.parse` reads tool calls. Each tool
family describes its operations and handles execution. Use `PhoneControl` as a
reference when adding a family.

## Families

| Family | Prompt source | Run |
|--------|----------------|-----|
| Built-in | `AgentTools.systemBlock` | `AgentTools.run` |
| Phone access | `PhoneControl.toolLines()` | `PhoneControl.run` + accessibility (lab `github` and `control`; Play keeps the `nocontrol` stub) |
| Gmail, Calendar, … | `*Core.TOOL_LINES` when connected | `*Tools.run` |
| MCP | `McpSettings.prompt` + engine `lab_tools` | `McpLink.invoke` |

Built-ins and connectors use **short prose** in the system message (prefill cost). MCP also sets **`lab_tools`** on the system JSON. Phone tools never use `lab_tools` in normal chat—they follow the same prose + parse path as timers.

## Add a tool family

1. **`toolLines()`** — compact `name: args` lines appended via `ChatActivity.agentToolsBlock()` → `AgentTools.systemBlock(…, phoneLines, …)`.
2. **`handles(name)`** — register in `ChatActivity.generate` next to `PhoneControl.handles`.
3. **`run(…)`** — return `AgentTools.Result` or open a loop (phone).
4. **Flavor** — real implementation in `src/phonecontrol` for the lab GitHub build; stub in `src/nocontrol` so Play does not ship the accessibility service.

## MCP discovery and routing

See the [provider table and discovery examples](local-dev-mcp.md#find-a-tool) for the public contract. The app builds the catalog in three steps.

1. `AgentTools.systemBlockOpenMcp` supplies the date and call format. `McpSettings.prompt` adds the discovery functions and provider summary. The template receives discovery definitions through `lab_tools`. Use `promptWithToolIndex` only in host tests.
2. `list_tools` and `search_tools` return available operations. Their names,
   glob syntax, result fields, and grouped-call rules are documented by
   `McpSuiteBridge`, `ToolGlob`, `AgentRpc`, and `McpToolChain`.
3. `McpSettings.matchesToolCall`, `resolveBinding`, and `McpSuiteBridge` route
   the call. `ConnectServer` returns client-owned functions for execution by
   the connecting agent.

Turning **Tools** off removes built-in and MCP instructions and definitions. Excluding a provider or denying its tools filters discovery results while keeping the provider in `list_tool_providers`. Tools can be registered, removed or expire during a chat.

## Provider names

Use a unique namespace of ASCII letters and digits. Names must be unique ignoring case. Trim a standalone `mcp` separated by a hyphen or underscore. For example, `mcp-socket` becomes `socket`, `termux-mcp` becomes `termux`, and `zword-mcp` becomes `zword`. Keep `adbmcp` intact. The built-in provider uses `localfrontier`. The NewTermux bridge is internal.

## Approval

`ToolApproval` supplies the chat card, notification and confirmation prompt. Display labels and arguments are sanitized for control characters, bidirectional overrides and length. Permission checks use the original provider and tool identifiers.

## Related guides

- [Local discovery and coding tools](local-dev-mcp.md)
- [OpenAI-compatible Connect contract](../connect/README.md)
- [Hermes example](../connect/examples/hermes/README.md)
