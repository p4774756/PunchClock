#!/usr/bin/env python3
"""#1578 verify-render-deploy.sh 的單元測試：用本機 mock server 假裝 Render API 與網站。"""
import json
import os
import subprocess
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "verify-render-deploy.sh"
SHA = "c7479ab91f633e34976937db208fd34aece1dd9b"
NEW = "1111111aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
SERVICE = "srv-test"


def deploy(dep_id, sha, status, created, finished=None):
    return {"id": dep_id, "status": status, "createdAt": created,
            "finishedAt": finished, "commit": {"id": sha, "message": "m"}}


def wrapped(items):  # 真實 REST API 的格式：[{deploy: {...}, cursor: ...}]
    return [{"deploy": d, "cursor": "x"} for d in items]


class Mock:
    """deploy_steps：每次查詢依序回傳一組；用完重複最後一組。"""

    def __init__(self, deploy_steps, site=None, api_status=200):
        self.deploy_steps = deploy_steps
        self.calls = 0
        self.api_status = api_status
        self.site = site if site is not None else {
            "/": (200, "<html>ok</html>"),
            "/ping": (200, '{"message":"pong"}'),
            "/api/site-version": (200, json.dumps({"commit": SHA, "buildTime": "t"})),
        }
        self.seen_auth = []
        mock = self

        class H(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def _send(self, code, body):
                data = body.encode() if isinstance(body, str) else body
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def do_GET(self):
                path = self.path.split("?")[0]
                if path == f"/v1/services/{SERVICE}/deploys":
                    mock.seen_auth.append(self.headers.get("Authorization"))
                    if mock.api_status != 200:
                        return self._send(mock.api_status, "{}")
                    i = min(mock.calls, len(mock.deploy_steps) - 1)
                    mock.calls += 1
                    return self._send(200, json.dumps(mock.deploy_steps[i]))
                if path in mock.site:
                    code, body = mock.site[path]
                    return self._send(code, body)
                return self._send(404, "{}")

        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), H)
        self.base = f"http://127.0.0.1:{self.httpd.server_address[1]}"
        threading.Thread(target=self.httpd.serve_forever, daemon=True).start()

    def close(self):
        self.httpd.shutdown()
        self.httpd.server_close()


def run(mock, *args, key="secret-test-key", env_extra=None, sha=SHA):
    env = {k: v for k, v in os.environ.items() if not k.startswith(("RENDER_", "VERIFY_", "SITE_URL", "GITHUB_"))}
    env.update({"RENDER_API_BASE": mock.base + "/v1", "RENDER_SERVICE_ID": SERVICE, "SITE_URL": mock.base})
    if key:
        env["RENDER_API_KEY"] = key
    env.update(env_extra or {})
    p = subprocess.run(["bash", str(SCRIPT), sha, "--interval", "1", "--timeout", "6", *args],
                       env=env, capture_output=True, text=True, timeout=60)
    return p.returncode, p.stdout + p.stderr


class VerifyRenderDeploy(unittest.TestCase):
    def setUp(self):
        self.mocks = []

    def tearDown(self):
        for m in self.mocks:
            m.close()

    def mk(self, *a, **kw):
        m = Mock(*a, **kw)
        self.mocks.append(m)
        return m

    def test_live_with_wrapped_api_format(self):
        m = self.mk([wrapped([deploy("dep-1", SHA, "live", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")])])
        code, out = run(m)
        self.assertEqual(code, 0, out)
        self.assertIn("dep-1", out)
        self.assertIn("2026-12-09T06:01:00Z", out)
        self.assertIn("HTTP 200", out)
        self.assertEqual(m.seen_auth[0], "Bearer secret-test-key")
        self.assertNotIn("secret-test-key", out)

    def test_waits_for_build_then_live_unwrapped(self):
        building = [deploy("dep-1", SHA, "build_in_progress", "2026-12-09T06:00:00Z")]
        live = [deploy("dep-1", SHA, "live", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")]
        m = self.mk([[], building, live])
        code, out = run(m)
        self.assertEqual(code, 0, out)
        self.assertIn("build_in_progress", out)
        self.assertGreaterEqual(m.calls, 3)

    def test_build_failed_fails(self):
        m = self.mk([[deploy("dep-1", SHA, "build_failed", "2026-12-09T06:00:00Z")]])
        code, out = run(m)
        self.assertEqual(code, 1)
        self.assertIn("build_failed", out)
        self.assertIn("::error::", out)

    def test_timeout_while_building(self):
        m = self.mk([[deploy("dep-1", SHA, "update_in_progress", "2026-12-09T06:00:00Z")]])
        code, out = run(m, "--timeout", "3")
        self.assertEqual(code, 1)
        self.assertIn("逾時", out)

    def test_no_deploy_skips_by_default(self):
        m = self.mk([[deploy("dep-0", "0" * 40, "live", "2026-12-09T05:00:00Z")]])
        code, out = run(m, "--appear-timeout", "2")
        self.assertEqual(code, 0, out)
        self.assertIn("::warning::", out)

    def test_no_deploy_can_fail(self):
        m = self.mk([[]])
        code, out = run(m, "--appear-timeout", "2", env_extra={"VERIFY_MISSING_DEPLOY": "fail"})
        self.assertEqual(code, 1)
        self.assertIn("沒有為 commit", out)

    def test_superseded_follows_successor(self):
        old = deploy("dep-1", SHA, "deactivated", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")
        new = deploy("dep-2", NEW, "live", "2026-12-09T06:10:00Z", "2026-12-09T06:11:00Z")
        site = {"/": (200, "ok"), "/ping": (200, "pong"),
                "/api/site-version": (200, json.dumps({"commit": NEW, "buildTime": "t"}))}
        m = self.mk([[new, old]], site=site)
        code, out = run(m)
        self.assertEqual(code, 0, out)
        self.assertIn("取代", out)
        self.assertIn("dep-2", out)

    def test_canceled_without_successor_fails(self):
        m = self.mk([[deploy("dep-1", SHA, "canceled", "2026-12-09T06:00:00Z")]])
        code, out = run(m)
        self.assertEqual(code, 1)
        self.assertIn("沒有後續部署", out)

    def test_version_mismatch_fails(self):
        site = {"/": (200, "ok"), "/ping": (200, "pong"),
                "/api/site-version": (200, json.dumps({"commit": "2222222" + "b" * 33, "buildTime": "t"}))}
        m = self.mk([[deploy("dep-1", SHA, "live", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")]], site=site)
        code, out = run(m, "--timeout", "3")
        self.assertEqual(code, 1)
        self.assertIn("不符", out)

    def test_missing_site_version_endpoint_fails(self):
        site = {"/": (200, "ok"), "/ping": (200, "pong")}
        m = self.mk([[deploy("dep-1", SHA, "live", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")]], site=site)
        code, out = run(m, "--timeout", "3")
        self.assertEqual(code, 1)
        self.assertIn("/api/site-version HTTP 404", out)

    def test_homepage_down_fails(self):
        site = {"/": (503, "x"), "/ping": (200, "pong"),
                "/api/site-version": (200, json.dumps({"commit": SHA}))}
        m = self.mk([[deploy("dep-1", SHA, "live", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")]], site=site)
        code, out = run(m, "--timeout", "3")
        self.assertEqual(code, 1)
        self.assertIn("首頁 HTTP 503", out)

    def test_bad_api_key_fails_fast(self):
        m = self.mk([[]], api_status=401)
        code, out = run(m)
        self.assertEqual(code, 1)
        self.assertIn("RENDER_API_KEY 無效", out)

    def test_no_key_is_usage_error(self):
        m = self.mk([[]])
        code, out = run(m, key=None)
        self.assertEqual(code, 2)
        self.assertIn("RENDER_API_KEY", out)

    def test_site_only_mode_needs_no_key(self):
        m = self.mk([[]])
        code, out = run(m, "--site-only", key=None)
        self.assertEqual(code, 0, out)
        self.assertEqual(m.calls, 0)

    def test_short_sha_prefix_matches(self):
        m = self.mk([[deploy("dep-1", SHA, "live", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")]])
        code, out = run(m, sha=SHA[:7])
        self.assertEqual(code, 0, out)

    def test_bad_sha_is_usage_error(self):
        m = self.mk([[]])
        code, _ = run(m, sha="xyz")
        self.assertEqual(code, 2)

    def test_summary_file(self):
        import tempfile
        m = self.mk([[deploy("dep-1", SHA, "live", "2026-12-09T06:00:00Z", "2026-12-09T06:01:00Z")]])
        with tempfile.NamedTemporaryFile("r", suffix=".md") as f:
            code, out = run(m, env_extra={"GITHUB_STEP_SUMMARY": f.name})
            self.assertEqual(code, 0, out)
            self.assertIn("dep-1", Path(f.name).read_text())


if __name__ == "__main__":
    unittest.main()
