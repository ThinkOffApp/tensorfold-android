"""Exercise the report CLI with local Harbor fixtures. No phone, SSH or model required."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class ReportTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.trial = self.root / "jobs/job/sample__123"

    def report(self, *args, expected=0):
        script = Path(__file__).with_name("phone-bench-report.py")
        proc = subprocess.run([sys.executable, script, "--local", self.root, *args],
                              capture_output=True, text=True, timeout=5)
        self.assertEqual(proc.returncode, expected, proc.stderr)
        return proc.stdout

    def test_live_trial(self):
        (self.trial / "agent").mkdir(parents=True)
        (self.trial / "config.json").write_text('{"agent":{"name":"terminus-2"}}')
        path = self.trial / "agent/trajectory.json"
        path.write_text("{")
        self.assertIn("read_errors", self.report())
        path.write_text(json.dumps({
            "steps": [{"source": "user"}, {"source": "agent", "message": "secret",
                       "tool_calls": [{}, {}, {}],
                       "observation": {"results": [{}, {}]}}],
            "final_metrics": {"total_completion_tokens": 267}}))
        report = self.report()
        self.assertNotIn("secret", report)
        row = json.loads(report.splitlines()[-1])
        self.assertEqual((row["agent_turns"], row["observations"], row["completion_tokens"]),
                         (1, 2, 267))
        self.assertIsNone(row["result"])
        self.assertEqual(row["tool_calls"], 3)

    def test_process_exit_without_trial(self):
        (self.root / "exit").write_text("0\n")
        self.assertIn("No trials", self.report("--wait", expected=1))

    def test_wait_for_failed_trial_before_process_exit(self):
        (self.trial / "verifier").mkdir(parents=True)
        (self.trial / "exception.txt").write_text("details\ntmux failed\n")
        (self.trial / "verifier/reward.txt").write_text("0\n")
        early = json.loads(self.report().splitlines()[-1])
        self.assertIsNone(early["result"])
        self.assertEqual(early["pending_exception"], "tmux failed")
        self.assertEqual(early["pending_reward"], "0")
        (self.trial / "result.json").write_text(json.dumps({
            "exception_info": {"exception_message": "tmux failed", "exception_traceback": "details"}}))
        report = self.report("--wait")
        self.assertIn("tmux failed", report)
        self.assertNotIn("pending_reward", report)
        self.assertNotIn("details", report)
        self.assertIn("details", self.report("--traceback"))

    def test_timeout_does_not_write_exit(self):
        self.report("--wait", "--timeout", "1", expected=124)
        self.assertFalse((self.root / "exit").exists())


if __name__ == "__main__":
    unittest.main()
