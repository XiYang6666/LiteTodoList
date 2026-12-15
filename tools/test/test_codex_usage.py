import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET


class UsageTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.home = self.root / "data"
        self.script = self.root / "codex usage.py"
        self.card = self.root / "assets/codex-usage.svg"
        shutil.copy(Path(__file__).resolve().parents[1] / "codex_usage.py", self.script)
        self.run_cmd("git", "init", "-b", "main")

    def run_cmd(self, *args, check=True):
        env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
        env.update(CODEX_HOME=str(self.home), GIT_CONFIG_GLOBAL=os.devnull,
                   GIT_CONFIG_NOSYSTEM="1")
        result = subprocess.run(args, cwd=self.root, env=env, capture_output=True)
        if check:
            self.assertEqual(result.returncode, 0, result.stderr)
        return result

    def log(self, name, model, total, cwd=None):
        path = self.home / name
        path.parent.mkdir(parents=True, exist_ok=True)
        usage = {"total_tokens": total, "input_tokens": total - 1, "output_tokens": 1}
        events = [
            {"type": "session_meta", "payload": {"id": "one", "cwd": str(cwd or self.root)}},
            {"type": "turn_context", "payload": {"model": model}},
            {"type": "event_msg", "timestamp": f"2026-01-0{total // 100}T00:00:00Z",
             "payload": {"type": "token_count", "info": {"total_token_usage": usage}}},
        ]
        path.write_text("".join(json.dumps(e) + "\n" for e in events) + '{"partial"', encoding="utf8")

    def test_commit(self):
        self.log("sessions/new.jsonl", "auto/b&c", 300)
        self.log("archived_sessions/old.jsonl", "a", 100, self.root / "src")
        self.log("sessions/copy.jsonl", "a", 100)
        self.log("sessions/ignored.jsonl", "private", 900, self.root.parent)
        self.run_cmd(sys.executable, self.script, "install")
        self.run_cmd("git", "add", self.script.name)
        self.run_cmd("git", "-c", "user.name=Test", "-c", "user.email=test@example.org",
                     "commit", "-m", "test\n\nCo-authored-by: Codex <codex@openai.com>")
        svg = self.run_cmd("git", "show", "HEAD:assets/codex-usage.svg").stdout
        text = " ".join(ET.fromstring(svg).itertext())
        self.assertIn("300 tokens · 1 sessions", text)
        self.assertIn("b&c", text)
        self.assertIn("66.67%", text)
        self.assertNotIn("private", text)
        self.card.write_text("manual change")
        self.run_cmd(sys.executable, self.script, "hook")
        self.assertEqual(self.card.read_text(), "manual change")

    def test_existing_hook_and_no_data(self):
        hook = self.root / ".git/hooks/pre-commit"
        hook.parent.mkdir(exist_ok=True)
        hook.write_text("existing")
        self.assertNotEqual(self.run_cmd(sys.executable, self.script, "install", check=False).returncode, 0)
        self.assertEqual(hook.read_text(), "existing")
        self.run_cmd(sys.executable, self.script, "generate")
        self.assertFalse(self.card.exists())
