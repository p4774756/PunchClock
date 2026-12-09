#!/usr/bin/env python3
"""#1577 check-dockerfile-modules.py 的單元測試（用暫存的假專案）。"""
import importlib.util
import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("check", HERE / "check-dockerfile-modules.py")
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)

NS = 'xmlns="http://maven.apache.org/POM/4.0.0"'


def pom(modules=()):
    mods = "".join(f"<module>{m}</module>" for m in modules)
    body = f"<modules>{mods}</modules>" if modules else ""
    return f'<project {NS}><modelVersion>4.0.0</modelVersion>{body}</project>'


def make_repo(root: Path, plugin_mods, docker_copies):
    (root / "plugins").mkdir(parents=True)
    (root / "server").mkdir()
    (root / "pom.xml").write_text(pom(["shared", "plugins", "server"]))
    (root / "shared").mkdir()
    (root / "shared/pom.xml").write_text(pom())
    (root / "server/pom.xml").write_text(pom())
    (root / "plugins/pom.xml").write_text(pom(plugin_mods))
    for m in plugin_mods:
        (root / "plugins" / m).mkdir()
        (root / "plugins" / m / "pom.xml").write_text(pom())
    lines = ["FROM maven AS build", "COPY pom.xml .", *[f"COPY {c} {c}" for c in docker_copies]]
    (root / "server/Dockerfile").write_text("\n".join(lines) + "\n")


def run(root):
    buf = io.StringIO()
    with redirect_stdout(buf):
        code = check.main(["x", str(root)])
    return code, buf.getvalue()


BASE = ["shared/pom.xml", "plugins/pom.xml", "server/pom.xml"]


class CheckDockerfileModules(unittest.TestCase):
    def test_all_listed_passes(self):
        with tempfile.TemporaryDirectory() as d:
            make_repo(Path(d), ["a", "b"], BASE + ["plugins/a/pom.xml", "plugins/b/pom.xml"])
            code, out = run(d)
            self.assertEqual(code, 0, out)

    def test_missing_plugin_module_fails_and_names_it(self):
        with tempfile.TemporaryDirectory() as d:
            make_repo(Path(d), ["a", "b"], BASE + ["plugins/a/pom.xml"])
            code, out = run(d)
            self.assertEqual(code, 1)
            self.assertIn("MISSING plugins/b/pom.xml", out)
            self.assertIn("::error", out)
            self.assertNotIn("MISSING plugins/a/pom.xml", out)

    def test_missing_top_level_module_fails(self):
        with tempfile.TemporaryDirectory() as d:
            make_repo(Path(d), [], ["shared/pom.xml", "plugins/pom.xml"])
            code, out = run(d)
            self.assertEqual(code, 1)
            self.assertIn("MISSING server/pom.xml", out)

    def test_copy_with_dot_slash_and_multiline(self):
        with tempfile.TemporaryDirectory() as d:
            make_repo(Path(d), ["a"], BASE)
            df = Path(d) / "server/Dockerfile"
            df.write_text(df.read_text() + "COPY ./plugins/a/pom.xml \\\n  plugins/a/pom.xml\n")
            code, out = run(d)
            self.assertEqual(code, 0, out)

    def test_copy_from_stage_does_not_count(self):
        with tempfile.TemporaryDirectory() as d:
            make_repo(Path(d), ["a"], BASE)
            df = Path(d) / "server/Dockerfile"
            df.write_text(df.read_text() + "COPY --from=build plugins/a/pom.xml /x\n")
            code, _ = run(d)
            self.assertEqual(code, 1)

    def test_real_repo_passes(self):
        code, out = run(HERE.parent)
        self.assertEqual(code, 0, out)


if __name__ == "__main__":
    unittest.main()
