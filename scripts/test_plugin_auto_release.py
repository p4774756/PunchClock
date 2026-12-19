#!/usr/bin/env python3
"""#1601 plugin-auto-release.py 自測：升版會發、未升版不發、tag 已存在跳過、minCore 太新會等待、沒寫說明會失敗。"""
import importlib.util
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("par", HERE / "plugin-auto-release.py")
par = importlib.util.module_from_spec(spec)
spec.loader.exec_module(par)

PARENT_POM = """<project><properties>
<syshelper.plugin.minCoreVersion>4.0.0</syshelper.plugin.minCoreVersion>
<syshelper.plugin.version>1.0.0</syshelper.plugin.version>
</properties></project>"""


def pom(pid, version=None, min_core=None):
    props = f"<syshelper.plugin.id>{pid}</syshelper.plugin.id>"
    if version:
        props += f"<syshelper.plugin.version>{version}</syshelper.plugin.version>"
    if min_core:
        props += f"<syshelper.plugin.minCoreVersion>{min_core}</syshelper.plugin.minCoreVersion>"
    return f"<project><properties>{props}</properties></project>"


def write(root, rel, text):
    path = Path(root, rel)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


def notes(version, *bullets):
    return f"## {version}\n\n" + "\n".join(f"- {b}" for b in bullets) + "\n"


class ReleaseNotesParsing(unittest.TestCase):
    def test_top_section_only(self):
        text = "## 1.2.0\n\n- 新的一\n- 新的二\n\n## 1.1.0\n\n- 舊的\n"
        self.assertEqual(par.release_notes_section(text, "1.2.0"), "- 新的一\n- 新的二")

    def test_version_mismatch_or_no_bullets(self):
        self.assertIsNone(par.release_notes_section("## 1.1.0\n\n- 舊的\n", "1.2.0"))
        self.assertIsNone(par.release_notes_section("## 1.2.0\n\n只有文字沒有條列\n", "1.2.0"))
        self.assertIsNone(par.release_notes_section("", "1.2.0"))
        self.assertIsNone(par.release_notes_section("- 沒標題\n", "1.2.0"))

    def test_heading_may_have_v_prefix(self):
        self.assertEqual(par.release_notes_section("## v1.2.0\n- 好\n", "1.2.0"), "- 好")


class PlanDecisions(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        write(self.root, "plugins/pom.xml", PARENT_POM)
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0", "4.4.36"))
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.2.0", "行情新功能"))
        write(self.root, "plugins/taiwan-id/pom.xml", pom("taiwan-id"))
        write(self.root, "plugins/demo-widget/pom.xml", pom("demo-widget", "1.11.0"))
        write(self.root, "plugins/demo-widget/RELEASE_NOTES.md", notes("1.11.0", "示範小工具新功能"))

    def tearDown(self):
        self.tmp.cleanup()

    def decide(self, manifest, tags=(), core="4.4.36"):
        plugins = par.read_plugins(self.root)
        return {d["id"]: d for d in par.plan(plugins, manifest, tags, core, self.root)}

    def test_reads_defaults_from_parent_pom(self):
        by_id = {p["id"]: p for p in par.read_plugins(self.root)}
        self.assertEqual(by_id["taiwan-id"]["version"], "1.0.0")
        self.assertEqual(by_id["taiwan-id"]["min_core"], "4.0.0")
        self.assertEqual(by_id["quote"]["min_core"], "4.4.36")

    def test_bump_is_released_with_notes(self):
        d = self.decide({"quote": "1.1.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"})
        self.assertEqual(d["quote"]["action"], "release")
        self.assertEqual(d["quote"]["notes"], "- 行情新功能")

    def test_not_bumped_is_not_released(self):
        d = self.decide({"quote": "1.2.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"})
        self.assertEqual({x["action"] for x in d.values()}, {"released"})

    def test_existing_tag_without_manifest_version_is_rerun(self):
        # #1745 tag 已存在、plugins.json 還沒有這版：重跑 Release plugin（不重打 tag）
        d = self.decide({"quote": "1.1.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"},
                        tags=["plugin-quote-v1.2.0"])
        self.assertEqual(d["quote"]["action"], "rerun")
        self.assertIn("plugin-quote-v1.2.0", d["quote"]["reason"])

    def test_existing_tag_with_manifest_version_is_not_rerun(self):
        # 清單已有這版 → released，什麼都不做（tag 存在是正常的）
        d = self.decide({"quote": "1.2.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"},
                        tags=["plugin-quote-v1.2.0"])
        self.assertEqual(d["quote"]["action"], "released")

    def test_rerun_needs_no_release_notes(self):
        # 說明已經在 tag 訊息裡，重跑不需要再讀 RELEASE_NOTES.md
        os.remove(os.path.join(self.root, "plugins/quote/RELEASE_NOTES.md"))
        d = self.decide({"quote": "1.1.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"},
                        tags=["plugin-quote-v1.2.0"])
        self.assertEqual(d["quote"]["action"], "rerun")

    def test_min_core_newer_than_latest_waits(self):
        d = self.decide({"quote": "1.1.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"}, core="4.4.35")
        self.assertEqual(d["quote"]["action"], "wait-core")
        self.assertIn("4.4.36", d["quote"]["reason"])
        # 主程式發版後同樣的輸入就會放行（補發）
        d = self.decide({"quote": "1.1.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"}, core="4.4.36")
        self.assertEqual(d["quote"]["action"], "release")

    def test_missing_notes_is_an_error(self):
        os.remove(os.path.join(self.root, "plugins/quote/RELEASE_NOTES.md"))
        d = self.decide({"quote": "1.1.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"})
        self.assertEqual(d["quote"]["action"], "missing-notes")

    def test_notes_for_other_version_do_not_count(self):
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.1.0", "舊版說明"))
        d = self.decide({"quote": "1.1.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"})
        self.assertEqual(d["quote"]["action"], "missing-notes")

    def test_several_bumps_all_listed_in_order(self):
        d = par.plan(par.read_plugins(self.root), {"quote": "1.0.0", "demo-widget": "1.10.0", "taiwan-id": "1.0.0"},
                     [], "4.4.36", self.root)
        self.assertEqual([x["id"] for x in d if x["action"] == "release"], ["demo-widget", "quote"])

    def test_plugin_missing_from_manifest_is_released_once(self):
        d = self.decide({"quote": "1.2.0", "taiwan-id": "1.0.0"})
        self.assertEqual(d["demo-widget"]["action"], "release")
        d = self.decide({"quote": "1.2.0", "taiwan-id": "1.0.0"}, tags=["plugin-demo-widget-v1.11.0"])
        self.assertEqual(d["demo-widget"]["action"], "rerun")

    def test_manifest_newer_than_pom_is_not_a_release(self):
        d = self.decide({"quote": "1.3.0", "taiwan-id": "1.0.0", "demo-widget": "1.11.0"})
        self.assertEqual(d["quote"]["action"], "released")


class RetiredPlugins(unittest.TestCase):
    """已下架外掛（scripts/plugins-retired.txt）不自動發版，也不因缺 RELEASE_NOTES.md 而失敗。"""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        subprocess.run(["git", "init", "-q"], cwd=self.root, check=True)
        write(self.root, "plugins/pom.xml", PARENT_POM)
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.2.0", "行情新功能"))
        # 目錄名與外掛 id 不同（plugins/formatter 的 id 是 json-sql-formatter），而且沒有 RELEASE_NOTES.md
        write(self.root, "plugins/formatter/pom.xml", pom("json-sql-formatter", "1.1.0"))
        write(self.root, "plugins/calculator/pom.xml", pom("calculator", "1.1.0"))
        write(self.root, "plugins/calculator/RELEASE_NOTES.md", notes("1.1.0", "計算機"))
        write(self.root, "plugins/git-tools/pom.xml", pom("git-tools", "1.2.0"))
        write(self.root, "plugins/git-tools/RELEASE_NOTES.md", notes("1.2.0", "Git 工具新功能"))
        write(self.root, "scripts/plugins-retired.txt", Path(HERE.parent, "scripts/plugins-retired.txt").read_text(encoding="utf-8"))

    def tearDown(self):
        self.tmp.cleanup()

    def run_plan(self, manifest, *extra):
        m = Path(self.root, "m.json")
        m.write_text(json.dumps({"plugins": [{"id": k, "version": v} for k, v in manifest.items()]}))
        out = Path(self.root, "plan.json")
        run = subprocess.run(["python3", str(HERE / "plugin-auto-release.py"), "plan", "--root", self.root,
                              "--manifest", str(m), "--latest-core", "v4.4.53", "--json-out", str(out), *extra],
                             capture_output=True, text=True)
        return run, {d["id"]: d for d in json.loads(out.read_text())}

    def test_reads_retired_ids_ignoring_comments(self):
        self.assertEqual(par.read_retired(self.root), {"acupoints", "calculator", "json-sql-formatter", "bbs", "quote", "openrct2", "doom", "dosbox"})
        self.assertEqual(par.read_retired(Path(self.root, "nowhere")), set())

    def test_retired_plugin_without_notes_is_skipped_not_an_error(self):
        # json-sql-formatter 不在 plugins.json，以前會變成 missing-notes 讓 Auto release plugins 失敗
        run, d = self.run_plan({"quote": "1.2.0", "calculator": "1.1.0"})
        self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
        self.assertEqual(d["json-sql-formatter"]["action"], "retired")
        self.assertEqual(d["calculator"]["action"], "retired")
        self.assertNotIn("missing-notes", run.stdout)

    def test_retired_plugin_is_never_released_even_if_bumped_or_tagged(self):
        write(self.root, "plugins/formatter/pom.xml", pom("json-sql-formatter", "1.2.0"))
        write(self.root, "plugins/formatter/RELEASE_NOTES.md", notes("1.2.0", "不該發"))
        plugins = par.read_plugins(self.root)
        retired = par.read_retired(self.root)
        for tags in ([], ["plugin-json-sql-formatter-v1.2.0"]):
            d = {x["id"]: x for x in par.plan(plugins, {"git-tools": "1.1.0"}, tags, "4.4.53", self.root, retired)}
            self.assertEqual(d["json-sql-formatter"]["action"], "retired")
            self.assertEqual(d["quote"]["action"], "retired")
            self.assertEqual(d["git-tools"]["action"], "release")
        run, d = self.run_plan({"quote": "1.2.0"}, "--only", "json-sql-formatter")
        self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
        self.assertEqual(d["json-sql-formatter"]["action"], "retired")

    def test_repo_retired_plugins_are_skipped_by_plan(self):
        root = str(HERE.parent)
        retired = par.read_retired(root)
        self.assertTrue(retired)
        d = par.plan(par.read_plugins(root), {}, [], "99.0.0", root, retired)
        for x in d:
            if x["id"] in retired:
                self.assertEqual(x["action"], "retired", x)
            else:
                self.assertNotEqual(x["action"], "retired", x)


class CheckNotesInGit(unittest.TestCase):
    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.com", *args],
                       cwd=self.root, check=True, capture_output=True)

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        subprocess.run(["git", "init", "-q"], cwd=self.root, check=True)
        write(self.root, "plugins/pom.xml", PARENT_POM)
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.1.0"))
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "base")
        self.base = subprocess.run(["git", "rev-parse", "HEAD"], cwd=self.root, capture_output=True,
                                   text=True).stdout.strip()

    def tearDown(self):
        self.tmp.cleanup()

    def test_bump_without_notes_fails_with_hint(self):
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        errors = par.check_notes(self.root, self.base)
        self.assertEqual(len(errors), 1)
        self.assertIn("## 1.2.0", errors[0])
        self.assertIn("RELEASE_NOTES.md", errors[0])

    def test_bump_with_notes_passes(self):
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.2.0", "好用"))
        self.assertEqual(par.check_notes(self.root, self.base), [])

    def test_no_bump_needs_nothing(self):
        write(self.root, "plugins/quote/Other.java", "class A {}")
        self.assertEqual(par.check_notes(self.root, self.base), [])

    def test_new_plugin_module_is_not_a_bump(self):
        write(self.root, "plugins/newone/pom.xml", pom("newone", "1.0.0"))
        self.assertEqual(par.check_notes(self.root, self.base), [])

    def commit(self, msg):
        self.git("add", "-A")
        self.git("commit", "-q", "-m", msg)
        return subprocess.run(["git", "rev-parse", "HEAD"], cwd=self.root, capture_output=True, text=True).stdout.strip()

    def test_head_rev_ignores_what_base_branch_did_after_branching(self):
        # PR 從 base 分出去只改 quote；之後 main 另外有人把 other 外掛升版（CI 的 merge commit 工作樹會帶進來）
        write(self.root, "plugins/other/pom.xml", pom("other", "1.0.0"))
        base = self.commit("add other")
        write(self.root, "plugins/quote/Other.java", "class A {}")
        head = self.commit("pr change")
        self.git("checkout", "-q", base)
        write(self.root, "plugins/other/pom.xml", pom("other", "1.1.0"))
        self.commit("main bumps other")
        self.git("merge", "-q", "--no-edit", head)
        self.assertEqual(len(par.check_notes(self.root, base)), 1, "只看工作樹會誤判成這個 PR 升了 other")
        self.assertEqual(par.check_notes(self.root, base, head), [])

    def test_head_rev_reads_notes_from_head(self):
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.2.0", "好用"))
        head = self.commit("bump with notes")
        write(self.root, "plugins/quote/RELEASE_NOTES.md", "")  # 工作樹被弄壞也不影響
        self.assertEqual(par.check_notes(self.root, self.base, head), [])
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.3.0"))
        bad = self.commit("bump without notes")
        self.assertEqual(len(par.check_notes(self.root, self.base, bad)), 1)

    def test_downgrade_is_reported(self):
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.0.5"))
        self.assertEqual(len(par.check_notes(self.root, self.base)), 1)

    def test_cli_exit_codes(self):
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        script = str(HERE / "plugin-auto-release.py")
        bad = subprocess.run(["python3", script, "check-notes", "--root", self.root, "--base", self.base],
                             capture_output=True, text=True)
        self.assertEqual(bad.returncode, 1)
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.2.0", "好用"))
        good = subprocess.run(["python3", script, "check-notes", "--root", self.root, "--base", self.base],
                              capture_output=True, text=True)
        self.assertEqual(good.returncode, 0)

    def test_plan_cli_writes_json_and_fails_on_missing_notes(self):
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        script = str(HERE / "plugin-auto-release.py")
        manifest = Path(self.root, "m.json")
        manifest.write_text(json.dumps({"plugins": [{"id": "quote", "version": "1.1.0"}]}))
        out = Path(self.root, "plan.json")
        run = subprocess.run(["python3", script, "plan", "--root", self.root, "--manifest", str(manifest),
                              "--latest-core", "v4.4.36", "--json-out", str(out)], capture_output=True, text=True)
        self.assertEqual(run.returncode, 1)
        self.assertIn("missing-notes", run.stdout)
        self.assertEqual(json.loads(out.read_text())[0]["action"], "missing-notes")
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.2.0", "好用"))
        run = subprocess.run(["python3", script, "plan", "--root", self.root, "--manifest", str(manifest),
                              "--latest-core", "v4.4.36", "--json-out", str(out)], capture_output=True, text=True)
        self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
        self.assertEqual(json.loads(out.read_text())[0]["action"], "release")


class PruneRetired(unittest.TestCase):
    """prune-retired：線上清單裡殘留的已下架外掛要被移除，其他外掛與 core 區段原樣保留。"""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        write(self.root, "scripts/plugins-retired.txt", Path(HERE.parent, "scripts/plugins-retired.txt").read_text(encoding="utf-8"))

    def tearDown(self):
        self.tmp.cleanup()

    def run_prune(self, manifest):
        m = Path(self.root, "live.json")
        m.write_text(json.dumps(manifest, ensure_ascii=False))
        out = Path(self.root, "pruned.json")
        run = subprocess.run(["python3", str(HERE / "plugin-auto-release.py"), "prune-retired", "--root", self.root,
                              "--manifest", str(m), "--out", str(out)], capture_output=True, text=True)
        return run, json.loads(out.read_text(encoding="utf-8"))

    def test_removes_retired_entries_and_keeps_the_rest(self):
        manifest = {"schema": 1, "core": {"version": "4.4.53"}, "plugins": [
            {"id": "git-tools", "version": "1.6.8", "notes": "說明"},
            {"id": "calculator", "version": "1.1.0"},
            {"id": "quote", "version": "1.7.0"},
            {"id": "json-sql-formatter", "version": "1.1.0"},
            {"id": "acupoints", "version": "1.0.0"},
            {"id": "bbs", "version": "1.1.1"},
        ]}
        run, out = self.run_prune(manifest)
        self.assertEqual(run.returncode, 3, run.stdout + run.stderr)
        self.assertIn("calculator", run.stdout)
        self.assertEqual([p["id"] for p in out["plugins"]], ["git-tools"])
        self.assertEqual(out["plugins"][0]["notes"], "說明")
        self.assertEqual(out["core"], {"version": "4.4.53"})
        self.assertEqual(out["schema"], 1)

    def test_clean_manifest_is_unchanged(self):
        manifest = {"core": {"version": "4.4.53"}, "plugins": [{"id": "git-tools", "version": "1.7.0"}]}
        run, out = self.run_prune(manifest)
        self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
        self.assertEqual(out, manifest)


class RealRepoState(unittest.TestCase):
    def test_every_plugin_with_notes_file_has_current_version_on_top(self):
        root = HERE.parent
        for p in par.read_plugins(str(root)):
            path = root / p["module"] / "RELEASE_NOTES.md"
            if path.exists():
                self.assertIsNotNone(par.release_notes_section(path.read_text(encoding="utf-8"), p["version"]),
                                     f"{path} 最上面應是 {p['version']}")


class SrcMainBumpGuard(unittest.TestCase):
    """PR 改了 plugins/<模組>/src/main/ 就必須升版並寫 RELEASE_NOTES.md。"""

    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.com", *args],
                       cwd=self.root, check=True, capture_output=True)

    def commit(self, msg):
        self.git("add", "-A")
        self.git("commit", "-q", "-m", msg)
        return subprocess.run(["git", "rev-parse", "HEAD"], cwd=self.root, capture_output=True,
                              text=True).stdout.strip()

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.git("init", "-q")
        write(self.root, "plugins/pom.xml", "<project><properties></properties></project>")
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.1.0"))
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.1.0", "舊的"))
        write(self.root, "plugins/quote/src/main/java/A.java", "class A {}")
        self.base = self.commit("base")

    def tearDown(self):
        self.tmp.cleanup()

    def errors(self):
        head = self.commit("pr")
        return par.check_src_bumped(self.root, self.base, head)

    def test_src_main_without_bump_fails(self):
        write(self.root, "plugins/quote/src/main/java/A.java", "class A { int x; }")
        errs = self.errors()
        self.assertEqual(len(errs), 1)
        self.assertIn("版號沒有往上加", errs[0])
        self.assertIn("quote", errs[0])

    def test_src_main_bump_without_notes_fails(self):
        write(self.root, "plugins/quote/src/main/java/A.java", "class A { int x; }")
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        errs = self.errors()
        self.assertEqual(len(errs), 1)
        self.assertIn("## 1.2.0", errs[0])

    def test_src_main_bump_with_notes_passes(self):
        write(self.root, "plugins/quote/src/main/resources/a.html", "<p>")
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        write(self.root, "plugins/quote/RELEASE_NOTES.md", notes("1.2.0", "新的") + "\n" + notes("1.1.0", "舊的"))
        self.assertEqual(self.errors(), [])

    def test_src_main_bump_with_stale_notes_fails(self):
        write(self.root, "plugins/quote/src/main/java/A.java", "class B {}")
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.2.0"))
        # 說明還停在 1.1.0
        self.assertEqual(len(self.errors()), 1)

    def test_test_only_change_needs_no_bump(self):
        write(self.root, "plugins/quote/src/test/java/ATest.java", "class ATest {}")
        self.assertEqual(self.errors(), [])

    def test_notes_only_change_needs_no_bump(self):
        write(self.root, "plugins/quote/README.md", "readme")
        self.assertEqual(self.errors(), [])

    def test_downgrade_with_src_change_fails(self):
        write(self.root, "plugins/quote/src/main/java/A.java", "class C {}")
        write(self.root, "plugins/quote/pom.xml", pom("quote", "1.0.0"))
        self.assertEqual(len(self.errors()), 1)

    def test_cli_fails_when_src_main_changed_without_bump(self):
        write(self.root, "plugins/quote/src/main/java/A.java", "class D {}")
        head = self.commit("pr")
        run = subprocess.run(["python3", str(HERE / "plugin-auto-release.py"), "check-notes", "--root", self.root,
                              "--base", self.base, "--head", head], capture_output=True, text=True)
        self.assertEqual(run.returncode, 1)
        self.assertIn("版號沒有往上加", run.stderr)


if __name__ == "__main__":
    unittest.main()
