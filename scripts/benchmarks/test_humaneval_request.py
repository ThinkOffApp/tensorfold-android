import gzip
import hashlib
import importlib.util
import json
import tempfile
from unittest.mock import patch
from pathlib import Path
import unittest
import coder_trials

path = Path(__file__).with_name("phone-humaneval.py")
spec = importlib.util.spec_from_file_location("phone_humaneval", path)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class HumanEvalRequestTest(unittest.TestCase):
    def test_grader_retry_reuses_the_original_answer(self):
        with tempfile.TemporaryDirectory() as folder:
            data = Path(folder) / "tasks.gz"
            raw = gzip.compress(b'{"task_id":"HumanEval/0","prompt":"sample"}')
            data.write_bytes(raw)
            args = ["runner", "--dataset", str(data), "--cases", "0", "--key-file", "unused",
                    "--run-dir", folder, "--prompt-profile", "control", "--effort", "off",
                    "--max-tokens", "1536"]
            response = {"choices": [{"message": {"content": "```py\npass\n```"}}]}
            with (patch("sys.argv", args), patch.object(module, "SHA256", hashlib.sha256(raw).hexdigest()),
                  patch.object(module, "read_key", return_value="unused"),
                  patch.object(module.shutil, "which", return_value=None),
                  patch.object(module, "phone_request", return_value=response) as phone,
                  patch.object(module, "grade", side_effect=["grader_error", "passed"]) as grader):
                self.assertEqual(module.main(), 2)
                self.assertEqual(module.main(), 0)
                phone.assert_called_once()
                self.assertEqual([call.args[2] for call in grader.call_args_list], ["pass", "pass"])

    def test_diagnostic_groups_are_disjoint_and_frozen(self):
        groups = [coder_trials.selected_cases(k) for k in ("pilot", "reserve", "slow")]
        self.assertEqual(list(map(len, groups)), [20, 31, 8])
        self.assertEqual(len(set().union(*groups)), 59)
        self.assertEqual(groups[2], [39, 75, 81, 86, 114, 116, 118, 130])

    def test_profiles_only_change_system_instructions(self):
        def body(profile):
            return module.request_body("qwen4-coder", "task", "default", 0, profile)
        control = body("control")
        self.assertFalse(control.pop("use_default_system_prompt"))
        self.assertEqual(control, body("server"))
        for profile in ("coder", "review"):
            trial = body(profile)
            system = trial["messages"].pop(0)
            self.assertEqual(system["role"], "system")
            self.assertNotIn("tool", system["content"].lower())
            self.assertEqual("edge case" in system["content"], profile == "review")
            self.assertEqual(trial, control)

    def test_historical_replay_and_incomplete_group(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            ids = coder_trials.selected_cases("pilot")
            (root / "run.json").write_text(json.dumps(dict(subset="pilot", cases=ids, prompt_profile="control")))
            high = coder_trials.ledger(coder_trials.HIGH)
            rows = [high[i] for i in ids]
            results = root / "results.jsonl"
            results.write_text("\n".join(map(json.dumps, rows)))
            summary = coder_trials.summary(root)
            self.assertEqual(summary["passed"], 7)
            self.assertEqual(summary["gained"], [])
            self.assertEqual(summary["lost"], [])
            self.assertEqual(summary["median_effective_tokens_per_second"], 8.848)
            self.assertFalse(summary["check_slowdown"])
            for row in rows:
                row["seconds"] *= 1.2
            results.write_text("\n".join(map(json.dumps, rows)))
            self.assertTrue(coder_trials.summary(root)["check_slowdown"])
            rows[-1]["status"] = "grader_error"
            results.write_text("\n".join(map(json.dumps, rows)))
            with self.assertRaises(ValueError):
                coder_trials.summary(root)

    def test_device_sample(self):
        text = "temperature: 371\nThermal Status: 2\n  86.5% 912/com.thinkoff.tensorfold.lab: 15% user"
        with patch("subprocess.check_output", return_value=text):
            self.assertEqual(coder_trials.phone_sample("device"),
                             dict(battery_c=37.1, thermal=2, app_cpu_pct=86.5))

    def test_omit_effort_with_custom_prompt_for_other_models(self):
        body = module.request_body("lfm3-1.7b", "task", "omit", 0, system_prompt="Check the result.")
        self.assertNotIn("reasoning_effort", body)
        self.assertEqual(body["messages"][0], {"role": "system", "content": "Check the result."})
        self.assertFalse(body["use_default_system_prompt"])

    def test_default_profile_does_not_override_reasoning_or_budget(self):
        body = module.request_body("qwen4-coder", "task", "default", 0)
        self.assertNotIn("reasoning_effort", body)
        self.assertNotIn("max_tokens", body)
        self.assertTrue(body["messages"][0]["content"].endswith("task"))

    def test_explicit_settings_are_preserved(self):
        body = module.request_body("qwen4-coder", "task", "off", 1536)
        self.assertEqual(body["reasoning_effort"], "off")
        self.assertEqual(body["max_tokens"], 1536)

    def test_resume_ignores_only_profile_creation_timestamp(self):
        old = {"advertised_profile": {"created": 1, "default_reasoning_effort": "high"}}
        new = {"advertised_profile": {"created": 2, "default_reasoning_effort": "high"}}
        self.assertEqual(module.stable_metadata(old), module.stable_metadata(new))
        new["advertised_profile"]["default_reasoning_effort"] = "off"
        self.assertNotEqual(module.stable_metadata(old), module.stable_metadata(new))
        self.assertEqual(old["advertised_profile"]["created"], 1)


if __name__ == "__main__":
    unittest.main()
