"""HumanEval grader payload. Execute only in the isolated grading container."""
import json
import sys


if __name__ == "__main__":
    source, tests, entry = json.load(sys.stdin)
    scope = {}
    try:
        exec(compile(source, "answer.py", "exec"), scope)
        exec(compile(tests, "tests.py", "exec"), scope)
        scope["check"](scope[entry])
    except BaseException as exc:
        print("TEST_ERROR", type(exc).__name__, flush=True)
        raise
    print("TEST_PASS", flush=True)
