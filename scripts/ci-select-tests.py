#!/usr/bin/env python3
"""#1580 依變更檔案決定 CI 要跑哪些測試（PR 才精簡；手動、不確定時一律完整）。
#1778 push 到 main 只改發版說明／純文件時也略過完整 Maven（清單不可用或改到其他檔案時仍完整）。

用法：
  python3 scripts/ci-select-tests.py --event pull_request --files-from changed.txt [--github-output $GITHUB_OUTPUT] [--summary $GITHUB_STEP_SUMMARY]
  git diff --name-only A...B | python3 scripts/ci-select-tests.py --event pull_request

輸出（key=value，寫到 --github-output，也印到 stdout）：
  mode          full | selective | none
  mvn_args      傳給 mvn 的 -pl 參數，例如 `-pl plugins/git-tools -am`；full 時為空字串
  run_maven     true/false  none 時不跑 mvn
  run_node      true/false  server 前端／js 測試
  run_notes     true/false  plugins-release-notes／plugins-release-check 自測
  run_docker_check true/false  check-dockerfile-modules 自測
  run_ci_select    true/false  本腳本自測
  run_verify_deploy true/false  verify-render-deploy.sh 自測
  run_plugin_release true/false  plugin-auto-release.py 自測
  run_core_notes true/false  core-release-notes.py 自測（#1746；只改 client/RELEASE_NOTES.md 也只跑這個）

判斷原則：不認得的路徑一律當成「要完整測試」，寧可慢也不漏測。
"""
import argparse
import fnmatch
import os
import sys

# 這些變動影響全部：一律完整測試
FULL_EXACT = {"pom.xml"}
FULL_PREFIXES = (
    "plugin-api/", "shared/", "client/", "client-dist/", ".github/",
    "plugins/plugin-manifest/", "atlas-src/",
)
# 不影響任何測試（文件、設定檔）
IGNORED_PREFIXES = ("docs/",)
IGNORED_EXACT = {"README.md", "AGENTS.md", ".gitignore", "LICENSE", "render.yaml"}
CORE_NOTES_FILE = "client/RELEASE_NOTES.md"
# scripts/ 底下有自己專屬自測的檔案
SCRIPT_SELFTESTS = [
    ("scripts/plugins-release-notes", "run_notes"),
    ("scripts/plugins-release-check", "run_notes"),
    ("scripts/plugins-release-prune", "run_notes"),
    ("scripts/core-release-notes", "run_core_notes"),
    ("scripts/test_core_release_notes", "run_core_notes"),
    ("scripts/plugin-auto-release", "run_plugin_release"),
    ("scripts/test_plugin_auto_release", "run_plugin_release"),
    ("scripts/check-dockerfile-modules", "run_docker_check"),
    ("scripts/test_check_dockerfile_modules", "run_docker_check"),
    ("scripts/verify-render-deploy", "run_verify_deploy"),
    ("scripts/test_verify_render_deploy", "run_verify_deploy"),
    # 這支自己的測試
    ("scripts/ci-select-tests", "run_ci_select"),
    ("scripts/test_ci_select_tests", "run_ci_select"),
]
# 這些腳本只在發版／打包時用，跟測試無關
SCRIPTS_NO_TEST = (
    "scripts/plugins-release-merge.sh",
)
NODE_SERVER_PATTERNS = (
    "server/src/test/js/*",
    "server/src/main/resources/*",
    "server/*.js", "server/*.mjs",
)
FLAGS = ["run_node", "run_notes", "run_docker_check", "run_ci_select", "run_verify_deploy", "run_plugin_release", "run_core_notes"]


def is_docs_only(f):
    """#1778 push 到 main 時可以略過完整測試的純文件／發版說明。"""
    if f in IGNORED_EXACT or f.startswith(IGNORED_PREFIXES):
        return True
    if f == CORE_NOTES_FILE:
        return True
    # 任何 .md：根目錄 README／AGENTS、plugins/<外掛>/RELEASE_NOTES.md、server/README.md 等
    return f.endswith(".md")


def classify_scope(files, root="."):
    """回傳 (scope, plugins)。
    plugin_only：至少一個變更檔，且每個檔都在 plugins/<模組>/ 底下，而 plugins/<模組>/pom.xml 存在。
    server_only：至少一個變更檔，且每個檔都在 server/ 底下。
    其他（含空清單、plugins/pom.xml、根 pom、client、plugin-api、workflow、混合）一律 full。"""
    files = [f.strip() for f in files if f.strip()]
    if not files:
        return "full", []
    plugins = []
    plugin_ok = True
    for f in files:
        parts = f.split("/")
        if (len(parts) >= 3 and parts[0] == "plugins"
                and os.path.isfile(os.path.join(root, "plugins", parts[1], "pom.xml"))):
            m = f"plugins/{parts[1]}"
            if m not in plugins:
                plugins.append(m)
        else:
            plugin_ok = False
    if plugin_ok:
        return "plugin_only", plugins
    if all(f.startswith("server/") for f in files):
        return "server_only", []
    return "full", []


def select_push(files, root="."):
    """#1778 push 到 main：只有全部都是純文件／發版說明才略過 Maven；其他（含沒有清單）一律完整測試。
    例外：合併後的 push 若只改外掛模組（plugins/<模組>/）或只改 server/，跟 PR 一樣只測相關模組。"""
    files = [f.strip() for f in files if f.strip()]
    if not files:
        return "full", [], {f: True for f in FLAGS}, ["push 沒有可用的變更檔案清單（before 不可用、tag 或手動）：完整測試"]
    non_docs = [f for f in files if not is_docs_only(f)]
    if non_docs:
        scope, _plugins = classify_scope(files, root)
        if scope in ("plugin_only", "server_only"):
            mode, modules, flags, reasons = select(files, "pull_request", root)
            if mode == "selective":
                return mode, modules, flags, [f"push 到 main：{scope}，跟 PR 一樣只測相關模組"] + reasons
        return "full", [], {f: True for f in FLAGS}, [f"push 改到 {non_docs[0]} 等非文件檔：完整測試"]
    flags = {f: False for f in FLAGS}
    if CORE_NOTES_FILE in files:
        # 主程式發版說明：只跑它的格式自測（輕量，不需要版號或 tag）
        flags["run_core_notes"] = True
    return "none", [], flags, ["push 只改發版說明／純文件：略過完整 Maven 測試"]


def select(files, event, root="."):
    """回傳 (mode, modules, flags, reasons)。"""
    flags = {f: False for f in FLAGS}
    reasons = []
    modules = []

    def add_module(m, why):
        if m not in modules:
            modules.append(m)
            reasons.append(f"模組 {m}：{why}")

    if event == "push":
        # #1778 只改發版說明／文件的 push 略過完整 Maven；清單由 workflow 在 before 可用時才提供。
        return select_push(files, root)

    if event != "pull_request":
        for f in flags:
            flags[f] = True
        return "full", [], flags, [f"事件是 {event}，不是 pull_request：完整測試"]

    files = [f.strip() for f in files if f.strip()]
    if not files:
        return "full", [], {f: True for f in flags}, ["沒有取得變更檔案清單：完整測試"]

    full_reason = None
    for f in files:
        if f in IGNORED_EXACT or f.startswith(IGNORED_PREFIXES) or (f.endswith(".md") and "/" not in f):
            continue
        if f == CORE_NOTES_FILE:
            # #1746 主程式發版說明只是文件：只跑它的格式自測，不跑 Maven／Windows。
            flags["run_core_notes"] = True
            continue
        if f in FULL_EXACT or f.startswith(FULL_PREFIXES):
            full_reason = full_reason or f"{f} 屬於核心／建置檔，影響全部模組"
            continue
        if f == "plugins/pom.xml":
            full_reason = full_reason or "plugins/pom.xml 影響所有外掛"
            continue
        if f.startswith("plugins/"):
            parts = f.split("/")
            if len(parts) >= 3 and os.path.exists(os.path.join(root, "plugins", parts[1], "pom.xml")):
                add_module(f"plugins/{parts[1]}", f"改了 {f}")
            elif len(parts) >= 3:
                full_reason = full_reason or f"{f} 的外掛模組不存在（可能被移除或改名），保守完整測試"
            else:
                full_reason = full_reason or f"{f} 不在任何外掛目錄內，保守完整測試"
            continue
        if f.startswith("server/"):
            add_module("server", f"改了 {f}")
            if any(fnmatch.fnmatch(f, p) for p in NODE_SERVER_PATTERNS) or f.endswith((".js", ".mjs", ".html", ".css")):
                flags["run_node"] = True
            continue
        if f.startswith("scripts/"):
            if f.startswith(SCRIPTS_NO_TEST):
                continue
            hit = False
            for prefix, flag in SCRIPT_SELFTESTS:
                if f.startswith(prefix):
                    flags[flag] = True
                    hit = True
            if not hit:
                full_reason = full_reason or f"{f} 是建置／打包腳本，保守完整測試"
            continue
        full_reason = full_reason or f"{f} 不在已知對應表，保守完整測試"

    if full_reason:
        return "full", [], {f: True for f in flags}, [full_reason]
    if modules:
        reasons.append("server 變動且改到前端／js：跑 node 測試" if flags["run_node"] else "")
        return "selective", modules, flags, [r for r in reasons if r]
    return "none", [], flags, reasons or ["只改文件或不需要 Maven 測試的檔案"]


def render(mode, modules, flags):
    out = {"mode": mode}
    if mode == "full":
        out["run_maven"] = "true"
        out["mvn_args"] = ""
    elif mode == "selective":
        out["run_maven"] = "true"
        out["mvn_args"] = "-pl " + ",".join(modules) + " -am"
    else:
        out["run_maven"] = "false"
        out["mvn_args"] = ""
    for f in FLAGS:
        out[f] = "true" if flags[f] else "false"
    return out


def summary_md(event, files, mode, modules, flags, reasons, run_windows=False, win_reason=""):
    lines = ["### 測試範圍", "", f"- 事件：`{event}`", f"- 模式：**{mode}**"]
    if mode == "selective":
        lines.append("- Maven 模組：" + "、".join(f"`{m}`" for m in modules) + "（含它依賴的模組）")
    elif mode == "full":
        lines.append("- Maven：完整測試")
    else:
        lines.append("- Maven：略過")
    lines.append("- Windows 測試：" + ("跑" if run_windows else "不跑") + f"（{win_reason}）")
    on = [f for f in FLAGS if flags[f]]
    lines.append("- 其他測試：" + ("、".join(on) if on else "無"))
    lines += ["", "原因：", *[f"- {r}" for r in reasons], "", f"<details><summary>變更檔案（{len(files)}）</summary>", ""]
    lines += [f"- `{f}`" for f in files[:200]]
    if len(files) > 200:
        lines.append(f"- …另外 {len(files) - 200} 個")
    lines += ["", "</details>", ""]
    return "\n".join(lines)


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--event", default="push")
    ap.add_argument("--files-from")
    ap.add_argument("--github-output")
    ap.add_argument("--summary")
    a = ap.parse_args(argv)
    if a.files_from:
        with open(a.files_from, encoding="utf-8") as fh:
            files = fh.read().splitlines()
    else:
        files = [] if sys.stdin.isatty() else sys.stdin.read().splitlines()
    mode, modules, flags, reasons = select(files, a.event)
    out = render(mode, modules, flags)
    run_windows, win_reason = windows_decision(files, a.event)
    out["run_windows"] = "true" if run_windows else "false"
    scope, scope_plugins = classify_scope(files)
    out["scope"] = scope
    out["plugin_only"] = "true" if scope == "plugin_only" else "false"
    out["server_only"] = "true" if scope == "server_only" else "false"
    out["plugins"] = ",".join(scope_plugins)
    text = "".join(f"{k}={v}\n" for k, v in out.items())
    sys.stdout.write(text)
    if a.github_output:
        with open(a.github_output, "a", encoding="utf-8") as fh:
            fh.write(text)
    if a.summary:
        with open(a.summary, "a", encoding="utf-8") as fh:
            fh.write(summary_md(a.event, [f for f in files if f.strip()], mode, modules, flags, reasons,
                                   run_windows, win_reason))
    return 0


# ---- #1603 Windows job：只在 PR 改到 client／plugin-api／plugins 時跑 ----
WINDOWS_PREFIXES = ("client/", "plugin-api/", "plugins/")
# 改到 Windows job 本身或它用的選擇腳本時也跑，才驗得到 Windows job；ui checks job（#1618／#1619）共用這個判斷。
WINDOWS_EXACT = (".github/workflows/java.yml", "scripts/ci-select-tests.py", "scripts/visual-baseline.py")


def windows_decision(files, event):
    """回傳 (run_windows, reason)。PR 改到 client／plugin-api／plugins 才跑；手動觸發一律跑；push 不跑。"""
    if event == "workflow_dispatch":
        return True, "手動觸發：跑 Windows 測試"
    if event != "pull_request":
        return False, f"事件是 {event}，不是 pull_request：不跑 Windows 測試"
    files = [f.strip() for f in files if f.strip()]
    if not files:
        return True, "沒有取得變更檔案清單：保守跑 Windows 測試"
    hits = [f for f in files if (f.startswith(WINDOWS_PREFIXES) and f != CORE_NOTES_FILE) or f in WINDOWS_EXACT]
    if hits:
        return True, f"改到 {hits[0]} 等 {len(hits)} 個 client／plugin-api／plugins 檔案"
    return False, "沒有改到 client／plugin-api／plugins：不跑 Windows 測試"


if __name__ == "__main__":
    sys.exit(main())

