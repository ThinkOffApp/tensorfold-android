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


if __name__ == "__main__":
    unittest.main()
