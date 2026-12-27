"""Standalone NewTermux MCP server.

Hosted in-process by LocalFrontier, and runnable later as stdio:

    python newtermux_mcp.py

The server does not modify NewTermux. Command execution needs the Android host
bridge, plus the permissions the user turned on while configuring it.
"""

from __future__ import annotations

import json
import sys

_META: dict = {}

_TOOLS = (
    {
        "name": "execute",
        "description": (
            "Run one command in NewTermux. background false shows a terminal session. "
            "background true runs hidden. capture false leaves the output for the user "
            "and returns without waiting."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "command": {
                    "type": "string",
                    "description": "Executable name or absolute path inside NewTermux",
                },
                "args": {
                    "type": "array",
                    "items": {"type": "string"},
                    "description": "Arguments passed to the executable",
                },
                "background": {
                    "type": "boolean",
                    "description": "true runs hidden; false opens a visible terminal session",
                },
                "capture": {
                    "type": "boolean",
                    "description": "false does not collect output and returns once the command is started",
                },
                "workdir": {
                    "type": "string",
                    "description": "Optional current working directory for this command in NewTermux, such as ~/projects/demo or an absolute path. It applies to this command only; when omitted, NewTermux chooses its default directory.",
                },
                "stdin": {"type": "string"},
                "timeout_ms": {"type": "integer"},
            },
            "required": ["command"],
        },
    },
)


def configure(cache_dir: str, meta_json: str) -> None:
    global _META
    _META = json.loads(meta_json) if meta_json else {}
    _META["cacheDir"] = cache_dir


def list_tools_json() -> str:
    return json.dumps(_TOOLS, separators=(",", ":"))


def call_tool(name: str, args_json: str) -> str:
    args = json.loads(args_json) if args_json else {}
    if name != "execute":
        raise ValueError(f"unknown tool: {name}")
    return execute(args)


def execute(args: dict) -> str:
    payload = _normalize(args)
    bridge = _bridge()
    if bridge is None:
        raise RuntimeError("NewTermux execute needs the Android host")
    return str(bridge.executeJson(json.dumps(payload, separators=(",", ":"))))


def _normalize(args: dict) -> dict:
    if not isinstance(args, dict):
        raise ValueError("arguments must be an object")
    command = args.get("command")
    if not isinstance(command, str) or not command.strip():
        raise ValueError("command is required")
    command = command.strip()
    if "\x00" in command or len(command) > 512:
        raise ValueError("command is invalid")
    raw_args = args.get("args", [])
    if raw_args is None:
        raw_args = []
    if not isinstance(raw_args, list) or len(raw_args) > 64:
        raise ValueError("args must be an array of at most 64 strings")
    clean_args = []
    for item in raw_args:
        if not isinstance(item, str) or "\x00" in item or len(item) > 4096:
            raise ValueError("each arg must be a string")
        clean_args.append(item)
    background = _flag(args, "background", False)
    capture = _flag(args, "capture", True)
    workdir = args.get("workdir")
    if workdir is not None and (not isinstance(workdir, str) or "\x00" in workdir or len(workdir) > 512):
        raise ValueError("workdir is invalid")
    stdin = args.get("stdin")
    if stdin is not None and (not isinstance(stdin, str) or len(stdin) > 32000):
        raise ValueError("stdin is invalid")
    timeout = args.get("timeout_ms", 60000)
    if timeout is None:
        timeout = 60000
    if not isinstance(timeout, int) or isinstance(timeout, bool) or timeout < 1000 or timeout > 600000:
        raise ValueError("timeout_ms must be an integer from 1000 to 600000")
    out = {
        "command": command,
        "args": clean_args,
        "background": background,
        "capture": capture,
        "timeout_ms": timeout,
    }
    if workdir:
        out["workdir"] = workdir
    if stdin is not None:
        out["stdin"] = stdin
    return out


def _flag(args: dict, key: str, default: bool) -> bool:
    if key not in args or args[key] is None:
        return default
    value = args[key]
    if not isinstance(value, bool):
        raise ValueError(f"{key} must be a boolean")
    return value


def _bridge():
    try:
        from com.thinkoff.tensorfold import NewTermuxBridge
    except Exception:
        return None
    return NewTermuxBridge


def _read_message() -> dict | None:
    headers = {}
    while True:
        line = sys.stdin.buffer.readline()
        if not line:
            return None
        if line in (b"\r\n", b"\n"):
            break
        key, _, value = line.decode("utf-8").partition(":")
        headers[key.strip().lower()] = value.strip()
    length = int(headers.get("content-length", "0"))
    if length <= 0:
        return None
    body = sys.stdin.buffer.read(length)
    return json.loads(body.decode("utf-8"))


def _write_message(message: dict) -> None:
    body = json.dumps(message, separators=(",", ":")).encode("utf-8")
    sys.stdout.buffer.write(f"Content-Length: {len(body)}\r\n\r\n".encode("ascii"))
    sys.stdout.buffer.write(body)
    sys.stdout.buffer.flush()


def _reply(req_id, result=None, error=None) -> None:
    message = {"jsonrpc": "2.0", "id": req_id}
    if error is not None:
        message["error"] = error
    else:
        message["result"] = result
    _write_message(message)


def main() -> None:
    while True:
        message = _read_message()
        if message is None:
            return
        method = message.get("method")
        req_id = message.get("id")
        if req_id is None:
            continue
        try:
            if method == "initialize":
                _reply(
                    req_id,
                    {
                        "protocolVersion": "2024-11-05",
                        "capabilities": {"tools": {}},
                        "serverInfo": {"name": "newtermux", "version": "0.1.0"},
                    },
                )
            elif method == "tools/list":
                _reply(req_id, {"tools": list(_TOOLS)})
            elif method == "tools/call":
                params = message.get("params") or {}
                text = call_tool(params.get("name", ""), json.dumps(params.get("arguments") or {}))
                _reply(req_id, {"content": [{"type": "text", "text": text}]})
            elif method == "ping":
                _reply(req_id, {})
            else:
                _reply(req_id, error={"code": -32601, "message": f"unknown method: {method}"})
        except Exception as exc:
            if method == "tools/call":
                _reply(
                    req_id,
                    {
                        "content": [{"type": "text", "text": str(exc)}],
                        "isError": True,
                    },
                )
            else:
                _reply(req_id, error={"code": -32000, "message": str(exc)})


if __name__ == "__main__":
    main()
