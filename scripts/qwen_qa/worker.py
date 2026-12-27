"""Run a bounded Python fixture in a fresh capability sandbox."""
import ast
import builtins
import ctypes
import json
import os
import resource
import sys

# The child sees only JSON arguments and submitted pure functions. No grader,
# workspace handles, network descriptors, API credentials, or hidden outputs.
def isolate():
    resource.setrlimit(resource.RLIMIT_CPU, (2, 2))
    resource.setrlimit(resource.RLIMIT_AS, (256 << 20, 256 << 20))
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    libc = ctypes.CDLL(None)
    if libc.cap_enter() != 0:
        raise RuntimeError("Capsicum unavailable")
    try:
        os.open("/", os.O_RDONLY)
    except OSError:
        return
    raise RuntimeError("Sandbox probe failed")


def run(files, calls):
    env = {"__builtins__": {n: getattr(builtins, n) for n in
           "set list dict tuple sorted min max sum enumerate zip range len str int bytes bool any all isinstance ValueError".split()}}
    methods = set("fromkeys replace add update append extend split splitlines strip join decode encode get values items keys pop setdefault startswith endswith copy union difference discard remove".split())
    for path, body in files.items():
        tree = ast.parse(body, path)
        if any(not isinstance(n, ast.FunctionDef) or n.decorator_list for n in tree.body):
            raise ValueError("Only plain function definitions are supported")
        for node in ast.walk(tree):
            if isinstance(node, (ast.Import, ast.ImportFrom, ast.Global, ast.Nonlocal, ast.ClassDef)):
                raise ValueError("No imports, classes or global declarations")
            if isinstance(node, ast.Attribute) and node.attr not in methods:
                raise ValueError("Unsupported method " + node.attr)
            if isinstance(node, ast.Name) and node.id.startswith("_"):
                raise ValueError("Private names unavailable")
        exec(compile(tree, path, "exec"), env)
    result = []
    for name, args in calls:
        try:
            value = env[name](*args)
            if len(repr(value)) > 8192:
                raise ValueError("Excessive result")
            result.append(value)
        except ValueError:
            result.append({"error": "invalid"})
    return result


if __name__ == "__main__":
    isolate()
    try:
        print(json.dumps({"values": run(**json.load(sys.stdin))}))
    except Exception as exc:
        print(json.dumps({"error": type(exc).__name__ + " " + str(exc)[:200]}))
