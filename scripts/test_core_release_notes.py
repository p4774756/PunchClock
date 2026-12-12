#!/usr/bin/env python3
"""#1746 core-release-notes.py 自測（也檢查 repo 裡真正的 client/RELEASE_NOTES.md 最上面一段格式正確）。"""
import importlib.util
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("crn", HERE / "core-release-notes.py")
crn = importlib.util.module_from_spec(spec)
spec.loader.exec_module(crn)

SAMPLE = """## 4.4.46

- 新功能 A（#1）
- 修正 B

## v4.4.45

- 舊版重點

## 4.4.44

只有文字、沒有條列
"""


class Sections(unittest.TestCase):
    def test_picks_requested_version_only(self):
        self.assertEqual(crn.section_for(SAMPLE, "4.4.46"), "- 新功能 A（#1）\n- 修正 B")
        self.assertEqual(crn.section_for(SAMPLE, "4.4.45"), "- 舊版重點")

    def test_missing_or_no_bullets_is_none(self):
        self.assertIsNone(crn.section_for(SAMPLE, "4.4.47"))
        self.assertIsNone(crn.section_for(SAMPLE, "4.4.44"))

    def test_normalize(self):
        self.assertEqual(crn.normalize("v4.4.46"), "4.4.46")
        self.assertEqual(crn.normalize("4.4.46"), "4.4.46")
        with self.assertRaises(ValueError):
            crn.normalize("4.4")

    def test_banned_wording(self):
        self.assertTrue(crn.problems("- 自動打卡"))
        self.assertFalse(crn.problems("- 定時開啟指定網址"))


class Cli(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = os.path.join(self.tmp.name, "RELEASE_NOTES.md")
        Path(self.path).write_text(SAMPLE, encoding="utf-8")

    def tearDown(self):
        self.tmp.cleanup()

    def cli(self, *args):
        return subprocess.run([sys.executable, str(HERE / "core-release-notes.py"), "--file", self.path, *args],
                              capture_output=True, text=True)

    def test_notes_prints_bullets_for_tag(self):
        r = self.cli("notes", "v4.4.46")
        self.assertEqual(r.returncode, 0)
        self.assertEqual(r.stdout.strip(), "- 新功能 A（#1）\n- 修正 B")

    def test_check_missing_version_fails_with_hint(self):
        r = self.cli("check", "v4.4.47")
        self.assertEqual(r.returncode, 1)
        self.assertIn("## 4.4.47", r.stderr)
        self.assertEqual(r.stdout.strip(), "")

    def test_check_ok(self):
        self.assertEqual(self.cli("check", "4.4.46").returncode, 0)

    def test_bad_version_format(self):
        self.assertEqual(self.cli("check", "latest").returncode, 2)

    def test_banned_word_fails(self):
        Path(self.path).write_text("## 4.4.50\n\n- 修正自動打卡\n", encoding="utf-8")
        r = self.cli("check", "4.4.50")
        self.assertEqual(r.returncode, 1)
        self.assertIn("打卡", r.stderr)

    def test_top(self):
        r = self.cli("top")
        self.assertEqual((r.returncode, r.stdout.strip()), (0, "4.4.46"))
        Path(self.path).write_text("## 4.4.50\n\n沒有條列\n", encoding="utf-8")
        self.assertEqual(self.cli("top").returncode, 1)


class RealFile(unittest.TestCase):
    def test_repo_notes_top_section_is_valid(self):
        r = subprocess.run([sys.executable, str(HERE / "core-release-notes.py"), "top"], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_repo_notes_versions_are_descending(self):
        text = (HERE.parent / "client" / "RELEASE_NOTES.md").read_text(encoding="utf-8")
        keys = [tuple(int(x) for x in v.split(".")) for v, _ in crn.sections(text)]
        self.assertEqual(keys, sorted(keys, reverse=True), "新版要放在最上面")
        self.assertEqual(len(keys), len(set(keys)), "版號不能重複")


if __name__ == "__main__":
    unittest.main()
