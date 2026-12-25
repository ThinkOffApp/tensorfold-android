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
        "name": "list_servers",
        "description": "List configured MCP servers with namespace prefixes, descriptions, and discoverable tool counts",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "list_tools",
        "description": "List every available MCP tool, or list tools from one MCP server by its configured name",
        "inputSchema": {
            "type": "object",
            "properties": {"name": {"type": "string", "description": "Optional configured MCP server name"}},
        },
    },
    {
        "name": "search_tools",
        "description": "Search enabled MCP tools by case-insensitive glob patterns for tool name and description",
        "inputSchema": {
            "type": "object",
            "properties": {"name": {"type": "string"}, "description": {"type": "string"}},
        },
    },
)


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
