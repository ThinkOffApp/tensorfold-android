"""Exercise the Android migration script against disposable host directories."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).with_name("migrate-upstream-models.sh").read_text()
MODELS = ("model", "model-listed", "lfm3-1.7b", "minicpm5-2b", "minicpm5-15b", "inkling2-exl3")


class Migration(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.root = Path(root.name)
        self.source = self.root / "com.thinkoff.tensorfold/files"
        self.target = self.root / "com.thinkoff.tensorfold.lab/files"
        self.play = self.root / "app.localfrontier.android/files"
        for path in (self.source, self.target, self.play):
            path.mkdir(parents=True)
        self.script = """
am() { echo 0; }
ps() { echo "$RUNNING"; }
run_as() { shift; "$@"; }
sync() { :; }
""" + SCRIPT.replace("base=/sdcard/Android/data", 'base="$FIXTURE"').replace("run-as", "run_as")
        assert "/sdcard/" not in self.script

    def invoke(self, *args, fail=False, running=""):
        result = subprocess.run(["sh", "-s", "--", *args], input=self.script,
                                capture_output=True, text=True,
                                env=dict(os.environ, FIXTURE=str(self.root), RUNNING=running))
        self.assertEqual(result.returncode != 0, fail, result.stdout + result.stderr)

    def populate(self, folder):
        folder.mkdir(parents=True, exist_ok=True)
        (folder / "nested files").mkdir()
        (folder / "nested files/license").write_bytes(b"license")
        (folder / ".metadata").write_bytes(b"mark")
        (folder / "model.bin").write_bytes(b"weights")

    def test_preview_and_move_all_folders(self):
        for name in MODELS:
            self.populate(self.source / name)
        (self.source / "chats").write_text("private")
        self.invoke("github")
        self.assertFalse(list(self.target.iterdir()))
        self.invoke("github", "--move")
        for name in MODELS:
            self.assertFalse(list((self.source / name).iterdir()))
            self.assertEqual((self.target / name / "nested files/license").read_bytes(), b"license")
            self.assertEqual((self.target / name / ".metadata").read_bytes(), b"mark")
            self.assertEqual((self.target / name / "model.bin").read_bytes(), b"weights")
        self.assertTrue((self.source / "chats").exists())
        self.assertFalse((self.target / "chats").exists())
        self.invoke("github", "--move")

    def test_play_copy_and_conflict_preflight(self):
        self.populate(self.play / "model")
        self.populate(self.play / "model-listed")
        self.populate(self.target / "model-listed")
        self.invoke("play", "--move", fail=True)
        self.assertFalse((self.target / "model").exists())
        self.assertTrue((self.play / "model/model.bin").exists())
        (self.target / "model-listed").rename(self.root / "other")
        self.invoke("play", "--copy")
        self.assertTrue((self.play / "model/model.bin").exists())
        self.assertTrue((self.target / "model/model.bin").exists())

    def test_in_use_and_mapped_source(self):
        self.populate(self.source / "model")
        for process in ("com.thinkoff.tensorfold:service", "com.thinkoff.tensorfold.lab"):
            self.invoke("github", "--move", fail=True, running=process)
        (self.source / "model/model-files.tsv").touch()
        self.invoke("github", "--move", fail=True)
        self.assertFalse(list(self.target.iterdir()))

    def test_resume_checks_existing_bytes(self):
        self.populate(self.source / "model")
        stage = self.target / ".lf-import-com.thinkoff.tensorfold-model"
        stage.mkdir()
        (stage / "model.bin").write_bytes(b"another")
        self.invoke("github", "--move", fail=True)
        self.assertTrue((self.source / "model/model.bin").exists())
        (stage / "model.bin").write_bytes(b"weights")
        self.invoke("github", "--move")
        self.assertEqual((self.target / "model/model.bin").read_bytes(), b"weights")


if __name__ == "__main__":
    unittest.main()
