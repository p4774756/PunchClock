#!/usr/bin/env python3
"""#1580 ci-select-tests.py 的單元測試。"""
import importlib.util
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("sel", HERE / "ci-select-tests.py")
sel = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sel)

ROOT = HERE.parent


def run(files, event="pull_request"):
    mode, modules, flags, reasons = sel.select(files, event, str(ROOT))
    return mode, modules, flags, reasons, sel.render(mode, modules, flags)


class SelectTests(unittest.TestCase):
    def test_single_plugin_only_runs_that_plugin(self):
        mode, mods, flags, _, out = run(["plugins/git-tools/src/test/java/A.java", "plugins/git-tools/pom.xml"])
        self.assertEqual(mode, "selective")
        self.assertEqual(mods, ["plugins/git-tools"])
        self.assertEqual(out["mvn_args"], "-pl plugins/git-tools -am")
        self.assertEqual(out["run_maven"], "true")
        self.assertEqual(out["run_node"], "false")
        self.assertEqual(out["run_notes"], "false")

    def test_two_plugins(self):
        _, mods, _, _, out = run(["plugins/git-tools/a", "plugins/schedule/b"])
        self.assertEqual(out["mvn_args"], "-pl plugins/git-tools,plugins/schedule -am")

    def test_plugin_api_runs_full(self):
        mode, _, _, _, out = run(["plugin-api/src/test/java/X.java"])
        self.assertEqual(mode, "full")
        self.assertEqual(out["mvn_args"], "")
        self.assertEqual(out["run_maven"], "true")
        self.assertEqual(out["run_node"], "true")

    def test_full_triggers(self):
        for f in ["pom.xml", "shared/src/main/java/A.java", "client/src/main/java/A.java",
                  "client-dist/pom.xml", ".github/workflows/java.yml", "plugins/pom.xml",
                  "plugins/plugin-manifest/syshelper-plugin.properties", "scripts/package-desktop-jlink-jpackage.sh",
                  "something-unknown/file.txt"]:
            with self.subTest(f=f):
                self.assertEqual(run([f, "plugins/git-tools/x"])[0], "full")

    def test_mixed_plugin_and_core_is_full(self):
        self.assertEqual(run(["plugins/git-tools/x", "client/src/A.java"])[0], "full")

    def test_push_and_other_events_are_full(self):
        for ev in ["workflow_dispatch", "schedule"]:
            with self.subTest(ev=ev):
                mode, _, flags, _, out = run(["plugins/git-tools/x"], ev)
                self.assertEqual(mode, "full")
                self.assertTrue(all(flags.values()))
        # push 到 main 只改外掛：跟 PR 一樣只測該外掛
        mode, _, _, _, out = run(["plugins/git-tools/x"], "push")
        self.assertEqual((mode, out["mvn_args"]), ("selective", "-pl plugins/git-tools -am"))

    def test_empty_file_list_is_full(self):
        self.assertEqual(run([])[0], "full")
        self.assertEqual(run(["", "  "])[0], "full")

    def test_docs_only_skips_maven(self):
        mode, _, _, _, out = run(["docs/a.md", "README.md", "AGENTS.md"])
        self.assertEqual(mode, "none")
        self.assertEqual(out["run_maven"], "false")
        self.assertEqual(out["run_node"], "false")

    def test_server_java_runs_server_without_node(self):
        mode, mods, flags, _, out = run(["server/src/main/java/com/example/A.java"])
        self.assertEqual((mode, mods), ("selective", ["server"]))
        self.assertEqual(out["run_node"], "false")

    def test_server_frontend_runs_node(self):
        _, _, _, _, out = run(["server/src/main/resources/static/app.js"])
        self.assertEqual(out["run_node"], "true")
        _, _, _, _, out = run(["server/src/test/js/office.test.mjs"])
        self.assertEqual(out["run_node"], "true")
        self.assertEqual(out["mvn_args"], "-pl server -am")

    def test_script_selftests(self):
        mode, _, _, _, out = run(["scripts/plugins-release-notes.sh"])
        self.assertEqual(mode, "none")
        self.assertEqual((out["run_notes"], out["run_maven"]), ("true", "false"))
        _, _, _, _, out = run(["scripts/plugins-release-check.sh"])
        self.assertEqual(out["run_notes"], "true")
        _, _, _, _, out = run(["scripts/check-dockerfile-modules.py"])
        self.assertEqual(out["run_docker_check"], "true")
        mode, _, _, _, out = run(["scripts/verify-render-deploy.sh"])
        self.assertEqual((mode, out["run_verify_deploy"], out["run_maven"]), ("none", "true", "false"))
        _, _, _, _, out = run(["scripts/ci-select-tests.py"])
        self.assertEqual(out["run_ci_select"], "true")
        mode, _, _, _, out = run(["scripts/plugin-auto-release.py"])
        self.assertEqual((mode, out["run_plugin_release"], out["run_maven"]), ("none", "true", "false"))

    def test_core_release_notes_only_runs_its_selftest(self):
        # #1746 只改主程式發版說明：不跑 Maven，只跑格式自測
        mode, _, _, _, out = run(["client/RELEASE_NOTES.md"])
        self.assertEqual((mode, out["run_core_notes"], out["run_maven"]), ("none", "true", "false"))
        mode, _, _, _, out = run(["scripts/core-release-notes.py"])
        self.assertEqual((mode, out["run_core_notes"], out["run_maven"]), ("none", "true", "false"))
        self.assertEqual(sel.windows_decision(["client/RELEASE_NOTES.md"], "pull_request")[0], False)
        self.assertEqual(sel.windows_decision(["client/src/A.java"], "pull_request")[0], True)

    def test_release_merge_script_needs_no_maven(self):
        self.assertEqual(run(["scripts/plugins-release-merge.sh"])[0], "none")

    def test_removed_plugin_module_is_full(self):
        mode, _, _, reasons, _ = run(["plugins/no-such-plugin/src/A.java"])
        self.assertEqual(mode, "full")

    def test_plugin_plus_script_selftest(self):
        mode, mods, _, _, out = run(["plugins/schedule/x", "scripts/plugins-release-notes-selftest.sh"])
        self.assertEqual((mode, mods, out["run_notes"]), ("selective", ["plugins/schedule"], "true"))

    def test_summary_and_cli(self):
        with tempfile.TemporaryDirectory() as d:
            files = Path(d) / "files.txt"
            files.write_text("plugins/git-tools/x\n")
            out, summary = Path(d) / "out", Path(d) / "sum.md"
            sel.main(["--event", "pull_request", "--files-from", str(files),
                      "--github-output", str(out), "--summary", str(summary)])
            self.assertIn("mvn_args=-pl plugins/git-tools -am", out.read_text())
            text = summary.read_text()
            self.assertIn("plugins/git-tools", text)
            self.assertIn("原因", text)

    def test_windows_only_for_client_plugin_prs(self):
        self.assertTrue(sel.windows_decision(["plugins/git-tools/pom.xml"], "pull_request")[0])
        self.assertTrue(sel.windows_decision(["client/src/A.java"], "pull_request")[0])
        self.assertTrue(sel.windows_decision(["plugin-api/src/A.java"], "pull_request")[0])
        self.assertTrue(sel.windows_decision([".github/workflows/java.yml"], "pull_request")[0])
        self.assertFalse(sel.windows_decision(["server/src/A.java"], "pull_request")[0])
        self.assertFalse(sel.windows_decision(["shared/src/A.java", "docs/x.md"], "pull_request")[0])
        self.assertFalse(sel.windows_decision(["plugins/git-tools/pom.xml"], "push")[0])
        self.assertTrue(sel.windows_decision([], "workflow_dispatch")[0])

    # ---- #1778 push 到 main ----
    def test_push_only_core_release_notes_skips_maven(self):
        mode, _, _, _, out = run(["client/RELEASE_NOTES.md"], "push")
        self.assertEqual((mode, out["run_maven"], out["run_core_notes"]), ("none", "false", "true"))
        self.assertEqual(out["run_node"], "false")
        self.assertEqual(sel.windows_decision(["client/RELEASE_NOTES.md"], "push")[0], False)

    def test_push_only_docs_skips_maven(self):
        for files in (["plugins/schedule/RELEASE_NOTES.md"], ["docs/releasing.md"], ["README.md", "AGENTS.md"],
                      ["client/RELEASE_NOTES.md", "plugins/bbs/RELEASE_NOTES.md", "docs/a.png", "server/README.md"]):
            with self.subTest(files=files):
                mode, _, _, _, out = run(files, "push")
                self.assertEqual((mode, out["run_maven"]), ("none", "false"))
        # 沒改主程式發版說明就不需要它的自測
        self.assertEqual(run(["docs/a.md"], "push")[4]["run_core_notes"], "false")

    def test_push_mixed_code_and_docs_is_full(self):
        for code in ["client/src/main/java/A.java", "pom.xml", "server/Dockerfile", ".github/workflows/java.yml",
                     "scripts/core-release-notes.py", "plugins/schedule/src/A.java", "plugins/schedule/pom.xml",
                     "server/src/main/resources/static/app.js", "unknown/file.txt"]:
            with self.subTest(code=code):
                mode, _, flags, _, out = run([code, "client/RELEASE_NOTES.md", "docs/a.md"], "push")
                self.assertEqual((mode, out["run_maven"]), ("full", "true"))
                self.assertTrue(all(flags.values()))
        self.assertEqual(run(["client/src/main/java/A.java"], "push")[0], "full")

    def test_push_zero_before_or_missing_list_is_full(self):
        # workflow 在 before 全 0 或找不到 commit 時不給清單
        for files in ([], [""], ["  "]):
            with self.subTest(files=files):
                mode, _, flags, _, out = run(files, "push")
                self.assertEqual((mode, out["run_maven"]), ("full", "true"))
                self.assertTrue(all(flags.values()))

    def test_push_tag_is_full(self):
        # tag push：workflow 不給清單，維持完整測試
        self.assertEqual(run([], "push")[0], "full")
        self.assertEqual(run(["plugins/git-tools/x"], "push")[0], "selective")

    def test_other_events_still_full_even_for_docs(self):
        for ev in ["workflow_dispatch", "schedule"]:
            with self.subTest(ev=ev):
                self.assertEqual(run(["client/RELEASE_NOTES.md"], ev)[0], "full")
                self.assertEqual(run([], ev)[0], "full")

    def test_push_cli_outputs_mode(self):
        with tempfile.TemporaryDirectory() as d:
            files = Path(d) / "files.txt"
            files.write_text("client/RELEASE_NOTES.md\n")
            out = Path(d) / "out"
            sel.main(["--event", "push", "--files-from", str(files), "--github-output", str(out)])
            text = out.read_text()
            self.assertIn("mode=none\n", text)
            self.assertIn("run_maven=false\n", text)
            self.assertIn("run_core_notes=true\n", text)


class ScopeClassifierTests(unittest.TestCase):
    def scope(self, files):
        return sel.classify_scope(files, str(ROOT))

    def test_single_plugin(self):
        self.assertEqual(self.scope(["plugins/pdf-tagger/pom.xml", "plugins/pdf-tagger/src/main/java/A.java"]),
                         ("plugin_only", ["plugins/pdf-tagger"]))

    def test_multi_plugin(self):
        scope, plugins = self.scope(["plugins/pdf-tagger/a", "plugins/schedule/b", "plugins/pdf-tagger/c"])
        self.assertEqual(scope, "plugin_only")
        self.assertEqual(plugins, ["plugins/pdf-tagger", "plugins/schedule"])

    def test_plugin_plus_root_pom_is_full(self):
        self.assertEqual(self.scope(["plugins/pdf-tagger/a", "pom.xml"])[0], "full")

    def test_plugin_plus_client_is_full(self):
        self.assertEqual(self.scope(["plugins/pdf-tagger/a", "client/src/A.java"])[0], "full")

    def test_plugin_plus_workflow_is_full(self):
        self.assertEqual(self.scope(["plugins/pdf-tagger/a", ".github/workflows/java.yml"])[0], "full")

    def test_plugins_pom_and_manifest_and_unknown_plugin_are_full(self):
        for f in ["plugins/pom.xml", "plugins/plugin-manifest/x.properties", "plugins/no-such-plugin/a"]:
            with self.subTest(f=f):
                self.assertEqual(self.scope([f])[0], "full")

    def test_server_only(self):
        self.assertEqual(self.scope(["server/src/main/java/A.java", "server/pom.xml"])[0], "server_only")
        self.assertEqual(self.scope(["server/a", "plugins/schedule/b"])[0], "full")

    def test_empty_is_full(self):
        for files in ([], [""], ["  "]):
            with self.subTest(files=files):
                self.assertEqual(self.scope(files)[0], "full")

    def test_push_server_only_is_selective(self):
        mode, _, flags, _, out = run(["server/src/main/resources/public/js/dashboard.js"], "push")
        self.assertEqual((mode, out["mvn_args"], out["run_node"]), ("selective", "-pl server -am", "true"))

    def test_push_plugin_plus_server_is_full(self):
        self.assertEqual(run(["server/a.java", "plugins/schedule/b"], "push")[0], "full")

    def test_push_client_or_workflow_is_full(self):
        for f in ["client/src/A.java", ".github/workflows/java.yml", "plugin-api/src/A.java", "pom.xml"]:
            with self.subTest(f=f):
                self.assertEqual(run([f], "push")[0], "full")


if __name__ == "__main__":
    unittest.main()
