import importlib.util
from pathlib import Path
import unittest

path = Path(__file__).with_name("phone-humaneval.py")
spec = importlib.util.spec_from_file_location("phone_humaneval", path)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class HumanEvalRequestTest(unittest.TestCase):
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
