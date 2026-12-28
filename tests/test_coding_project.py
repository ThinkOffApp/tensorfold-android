"""Exercise complete workspace transactions through the packaged stdio protocol."""
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys
import tempfile
import unittest
import uuid

WORKER = Path(__file__).resolve().parents[1] / "app/src/main/assets/coding/worker.py"


class Project(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve() / "project"
        self.root.mkdir()
        self.location = {}
        self.location = self.call("_open", path=str(self.root))

    def call(self, operation, *, error=None, budget=8192, rules=None, **arguments):
        request = dict(self.location, operation=operation, arguments=arguments,
                       budget=budget, token=uuid.uuid4().hex, rules=rules)
        raw = subprocess.check_output([sys.executable, "-I", "-S", WORKER],
                                      input=json.dumps(request).encode(), timeout=12)
        result = json.loads(raw)
        self.assertLessEqual(len(raw), budget)
        self.assertEqual(result["ok"], error is None, result)
        if error:
            self.assertEqual(result["error"]["code"], error, result)
        elif operation == "set_working_directory":
            self.location["cwd"] = result["cwd"]
        return result

    def test_pipe_drain_after_capture_limit_and_exit(self):
        # Exceed both pipe capacities. A closed reader fails the child before the marker.
        producer = self.root / "streams.py"
        producer.write_text("""
import os
for i in range(256):
    for fd in (1, 2):
        os.write(fd, b'x' * 8192)
open('drained', 'w').close()
""")
        result = self.call("exec_shell_command", command=shlex.join([sys.executable, str(producer)]),
                           max_output_size=32)
        self.assertTrue(result["truncated"])
        self.assertTrue((self.root / "drained").exists())
        self.assertEqual(32, len(result["stdout"]) + len(result["stderr"]))
        result = self.call("exec_shell_command", command="printf out; printf err >&2; sleep 8",
                           timeout=1, error="TIMEOUT")
        self.assertEqual(("out", "err"), (result["stdout"], result["stderr"]))
        self.assertLess(result["duration_ms"], 4000)

    def test_operator_command_environment(self):
        from unittest.mock import patch
        home = self.root.parent
        with patch.dict(os.environ, {"HOME": str(home)}):
            self.location["command_config"] = {"paths": ["~/my tools"], "wrapper": True}
            self.call("exec_shell_command", command="exit 0", error="WRAPPER_UNAVAILABLE")
            self.assertFalse(self.call("get_info")["wrapper_ready"])
            wrapper = home / ".local/bin/localfrontier-command-wrapper"
            wrapper.parent.mkdir(parents=True)
            sample = WORKER.with_name(wrapper.name).read_text()
            wrapper.write_text("#!/bin/sh\n" + sample.split("\n", 1)[1])
            wrapper.chmod(0o700)
            tools = home / "my tools"
            tools.mkdir()
            echo = tools / "lfprobe"
            echo.write_text('#!/bin/sh\nprintf "%s\\n" "$@"\ncat\n')
            echo.chmod(0o700)
            self.assertTrue(self.call("get_info")["wrapper_ready"])
            result = self.call("exec_shell_command", command="""lfprobe 'two words' '' '$HOME;*'""",
                               stdin="done", env={"TEST": "foo"})
            self.assertEqual(result["stdout"], "two words\n\n$HOME;*\ndone")
            self.assertEqual(result["cwd"], str(self.root))
            self.call("exec_shell_command", command="exit 0", rules=[], error="APPROVAL_REQUIRED")
            self.call("exec_shell_command", command="sleep 8", timeout=1, error="TIMEOUT")
            self.location["command_config"] = {"paths": ["relative"]}
            self.call("exec_shell_command", command="exit 0", error="INVALID_ARGUMENT")
            self.call("write_file", path="unaffected", content="ok")

    def test_filename_query_ranks_before_pagination(self):
        for i in range(9):
            (self.root / f"a{i}main.py").touch()
        (self.root / "main.py.old").touch()
        (self.root / "z").mkdir()
        (self.root / "z/Main.py").touch()
        hit = self.call("file_glob_search", query="main.py", limit=1)
        self.assertEqual(hit["matches"], ["z/Main.py"])
        self.assertTrue(hit["truncated"])
        page = self.call("file_glob_search", query="main.py", offset=1, limit=2)
        self.assertEqual(page["matches"], ["main.py.old", "a0main.py"])
        self.assertEqual(self.call("file_glob_search", include="main.py")["matches"], [])

    def test_review_edit_patch_and_verify(self):
        file = self.root / "sample.txt"
        original = "α\r\n \tbbb\rc\nfour\u2028five"
        file.write_bytes(original.encode("utf-16"))
        file.chmod(0o750)
        info = self.call("get_file_info", path="sample.txt")
        read = self.call("read_file", path="sample.txt", start_line=2, end_line=3)
        self.assertEqual(read["content"], " \tbbb\rc\n")
        self.assertEqual(read["line_ending"], "mixed")
        self.assertEqual(read["version"], info["version"])
        self.assertEqual(self.call("read_file", path="sample.txt", tail=1, line_mode="unicode")["content"], "five")
        edit = dict(path="sample.txt", expected_version=info["version"], match_whitespace=True,
                    edits=[dict(old_text=" bbb\nc", new_text="replacement")])
        self.assertIn("+replacement", self.call("edit_file", dry_run=True, **edit)["diff"])
        self.assertEqual(file.read_bytes(), original.encode("utf-16"))
        self.call("edit_file", **edit)
        self.call("edit_file", error="VERSION_CONFLICT", **edit)
        self.assertEqual(file.read_bytes(), "α\r\nreplacement\nfour\u2028five".encode("utf-16"))
        self.assertEqual(file.stat().st_mode & 0o777, 0o750)
        self.call("write_file", path="check", content="x\nx\n", create_only=True)
        self.call("edit_file", path="check", edits=[dict(old_text="x", new_text="z")], error="AMBIGUOUS_MATCH")
        patch = "--- a/check\n+++ b/check\n@@ -1,2 +1,2 @@\n x\n-x\n+y\n"
        create = "--- /dev/null\n+++ b/new\n@@ -0,0 +1 @@\n+z\n"
        self.call("apply_patch", patch=patch+create.replace("+z", "-invalid"), error="INVALID_ARGUMENT")
        self.assertEqual((self.root / "check").read_text(), "x\nx\n")
        self.call("apply_patch", patch=patch+create)
        self.call("append_file", path="new", content="more\n")
        self.assertEqual([r["content"] for r in self.call("read_multiple_files", paths=["check", "new"])["files"]],
                         ["x\ny\n", "z\nmore\n"])
        self.call("exec_shell_command", command="test \"$(cat check)\" = \"$(printf 'x\\ny')\"")

    def test_discovery_navigation_and_pagination(self):
        self.call("create_directory", path="src/sub")
        (self.root / ".gitignore").write_text("ignored\n*.bak\n!ok.bak\n")
        (self.root / ".editorconfig").write_text("[*.{kt,txt}]\nend_of_line=crlf\n")
        (self.root / ".gitattributes").write_text("*.kt text eol=lf\n")
        for name in ["src/sub/a.kt", "src/b.txt", "ignored", ".secret", "bad.bak", "ok.bak"]:
            self.call("write_file", path=name, content="before\nAfter\n")
        self.assertEqual((self.root / "src/b.txt").read_bytes(), b"before\r\nAfter\r\n")
        self.assertEqual((self.root / "src/sub/a.kt").read_bytes(), b"before\nAfter\n")
        (self.root / "src/cycle").symlink_to(self.root)
        (self.root / "src/binary").write_bytes(b"\0\0\0\0")
        self.assertEqual(self.call("file_glob_search", include="src/**/*.kt")["matches"], ["src/sub/a.kt"])
        self.assertEqual(len(self.call("directory_tree", max_depth=1)["matches"]), 2)
        args = dict(pattern="after", literal=True, ignore_case=True, follow_symlinks=True)
        self.assertEqual(self.call("grep_search", count_only=True, **args)["count"], 3)
        page = self.call("grep_search", files_only=True, limit=1, **args)
        self.assertEqual(page["matches"], ["ok.bak"])
        remaining = self.call("grep_search", offset=page["next_offset"], context_lines=1, **args)
        self.assertEqual(len(remaining["matches"]), 2)
        self.assertEqual(remaining["skipped"], 1)
        self.call("set_working_directory", path="src")
        self.call("copy_file", source="b.txt", destination="other")
        self.call("move_file", source="other", destination="moved")
        self.call("write_file", path="moved", content="no", create_only=True, error="ALREADY_EXISTS")
        self.assertEqual(self.call("get_info")["cwd"], str(self.root / "src"))
        self.call("write_file", path="many", content="line\n" * 2000)
        head = self.call("read_file", path="many", budget=2048)
        self.assertTrue(head["truncated"])
        self.assertEqual(head["end_line"] + 1, head["next_line"])

    def test_grants_are_bound_to_directory_tool_and_every_operand(self):
        src = self.root / "src"
        src.mkdir()
        (self.root / "other").mkdir()
        (src / "escape").symlink_to(self.root.parent)
        (src / "internal").symlink_to(self.root / "other")
        base = self.call("_grant", directory="src")
        rule = dict(base, operation="write_file", pattern="**/*.kt")
        args = dict(content="safe", rules=[rule])
        self.call("write_file", path="src/nested/lib.kt", **args)
        for path in ["src/not.kt.tmp", "src/../other/file.kt", "src/internal/file.kt", "src2/file.kt"]:
            self.call("write_file", path=path, error="APPROVAL_REQUIRED", **args)
        self.call("write_file", path="src/escape/out.kt", error="OUTSIDE_WORKSPACE", **args)
        self.call("append_file", path="src/nested/lib.kt", error="APPROVAL_REQUIRED", **args)
        self.call("move_file", source="src/nested/lib.kt", destination="other/file.kt",
                  rules=[dict(rule, operation="move_file")], error="APPROVAL_REQUIRED")
        self.call("apply_patch", rules=[dict(rule, operation="apply_patch")], error="APPROVAL_REQUIRED",
                  patch="--- /dev/null\n+++ b/src/file.kt\n@@ -0,0 +1 @@\n+a\n"
                        "--- /dev/null\n+++ b/other/file.kt\n@@ -0,0 +1 @@\n+b\n")
        self.assertFalse((src / "file.kt").exists())
        self.call("exec_shell_command", command="echo OK && echo extra", rules=[rule], error="APPROVAL_REQUIRED")
        src.rename(self.root / "old")
        src.mkdir()
        self.call("write_file", path="src/lib.kt", error="APPROVAL_REQUIRED", **args)
        self.assertEqual(list(src.iterdir()), [])

    def test_command_protocol_and_limits(self):
        (self.root / "cwd").mkdir()
        result = self.call("exec_shell_command", command='cat; printf "$FOO" >&2; exit 7', stdin="hello",
                           env={"FOO": "world"}, cwd="cwd", error="COMMAND_FAILED")
        self.assertEqual((result["stdout"], result["stderr"], result["exit_code"]), ("hello", "world", 7))
        self.assertEqual(self.call("get_info")["cwd"], str(self.root))
        self.assertTrue(self.call("exec_shell_command", command="printf 123456", max_output_size=3)["truncated"])
        self.call("exec_shell_command", command="sleep 12", timeout=1, error="TIMEOUT")
        self.call("exec_shell_command", command="echo should-not-run", timeout=0, error="INVALID_ARGUMENT")


if __name__ == "__main__":
    unittest.main()
