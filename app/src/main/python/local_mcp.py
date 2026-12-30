"""On-device MCP tools via Chaquopy (no HTTP listener, no adb reverse)."""

from __future__ import annotations

import json
import os
from datetime import datetime, timezone

_CACHE_DIR = ""
_META: dict = {}

_TOOLS = (
    {
        "name": "get_current_time",
        "description": "Current UTC time",
        "inputSchema": {
            "type": "object",
            "properties": {"timezone": {"type": "string"}},
            "required": ["timezone"],
        },
    },
    {
        "name": "read_engine_stderr",
        "description": "Tail of native engine stderr log from app cache",
        "inputSchema": {
            "type": "object",
            "properties": {"max_bytes": {"type": "integer"}},
        },
    },
    {
        "name": "app_build_info",
        "description": "Application id, version, and flavor",
        "inputSchema": {"type": "object", "properties": {}, "additionalProperties": False},
    },
    {
        "name": "list_tool_providers",
        "description": "List the tool provider registry with names, namespace prefixes, descriptions, enabled status, and distinct tool-name counts observed so far; a null count means no tool list has been recorded. Optional name filters providers with a case-insensitive exact name or glob.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "name": {"type": "string", "description": "Optional provider name or namespace prefix. Case-insensitive; * matches any text and ? matches one character. Try adbmcp for one provider."}
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "list_tools",
        "description": "List currently available tools in the tool registry. Optional name filters by provider name or namespace prefix using a case-insensitive exact name or glob. Omit name to list tools from all providers.",
        "inputSchema": {
            "type": "object",
            "properties": {"name": {"type": "string", "description": "Optional provider name or namespace prefix. Case-insensitive; * matches any text and ? matches one character. Try adbmcp for one provider."}},
            "additionalProperties": False,
        },
    },
    {
        "name": "search_tools",
        "description": "Search the tool registry without running tools. Use name for a known tool or description for a purpose. Both filters must match if combined.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "name": {"type": "string", "description": "Optional tool name, provider name or namespace. Case-insensitive; * matches any text and ? matches one character. Try read_file or *read*."},
                "description": {"type": "string", "description": "Optional glob for the tool's published description, for example *weather*. If name and description are both supplied, both must match."}
            },
            "additionalProperties": False,
        },
    },
)


for tool in _TOOLS[3:]:
    props = tool["inputSchema"]["properties"]
    props["examples"] = {"type": "boolean", "default": False, "description": "Include available example arguments."}
    props["name"]["description"] += " Separate alternatives with |, as in *termux*|adbmcp|a??."


def provider_tool(action):
    props = {"name": {"type": "string", "description": "Provider namespace, 1–32 ASCII letters or digits."}}
    if action in ("register", "update"):
        props.update(url={"type": "string", "description": "HTTP(S) MCP endpoint without secrets."},
                     scope={"type": "string", "enum": ["chat", "persistent"]},
                     enabled={"type": "boolean"})
    if action == "update":
        props["new_name"] = {"type": "string"}
    if action == "register":
        props["enabled"]["default"] = False
        props["scope"]["default"] = "chat"
    return {"name": action + "_tool_provider",
            "description": action.capitalize() + " a managed provider. Requires separate operator review.",
            "inputSchema": {"type": "object", "properties": props, "additionalProperties": False,
                            "required": ["name", "url"] if action == "register" else ["name"]}}


_TOOLS += tuple(provider_tool(action) for action in ("register", "update", "enable", "disable", "unregister"))


def configure(cache_dir: str, meta_json: str) -> None:
    global _CACHE_DIR, _META
    _CACHE_DIR = cache_dir
    _META = json.loads(meta_json)


def list_tools_json() -> str:
    return json.dumps(_TOOLS, separators=(",", ":"))


def call_tool(name: str, args_json: str) -> str:
    args = json.loads(args_json) if args_json else {}
    if name == "get_current_time":
        if args.get("timezone") != "UTC":
            raise ValueError("only UTC")
        return f"UTC {datetime.now(timezone.utc).isoformat()}"
    if name == "read_engine_stderr":
        path = os.path.join(_CACHE_DIR, "engine-stderr.log")
        if not os.path.isfile(path):
            return "(no engine-stderr.log yet — open chat once after install)"
        max_bytes = int(args.get("max_bytes") or 32768)
        max_bytes = max(256, min(max_bytes, 32768))
        with open(path, "rb") as f:
            data = f.read()
        return data[-max_bytes:].decode("utf-8", errors="replace")
    if name == "app_build_info":
        return (
            f"{_META.get('applicationId', '')} {_META.get('versionName', '')} "
            f"({_META.get('versionCode', '')}) flavor={_META.get('flavor', '')}"
        )
    raise ValueError(f"unknown tool: {name}")
