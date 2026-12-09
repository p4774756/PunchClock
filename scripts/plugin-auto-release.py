#!/usr/bin/env python3
"""#1601 外掛升版後自動發版：判斷哪些外掛該打 tag、檢查發版說明。

子指令：
  plan         依 main 上的 pom、plugins.json、現有 tag、最新主程式版本，決定每個外掛該怎麼辦（只看、不做事）。
  check-notes  CI 用：PR 把外掛的 syshelper.plugin.version 往上加時，plugins/<模組>/RELEASE_NOTES.md
               最上面一段必須是這個版號的繁中條列，否則失敗並提示怎麼補。
  notes        印出某個外掛這一版的 tag 訊息（RELEASE_NOTES.md 最上面一段，不含標題）。

判斷（plan）以「狀態」為準，不只看這次合併改了什麼，所以重跑、補發都安全：
  pom 版號 <= plugins.json 裡的版號         → released（已發過，什麼都不做）
  tag plugin-<id>-v<版號> 已存在            → tag-exists（避免重複發版；tag 已推但 workflow 沒跑完時請手動重跑 Release plugin）
  minCoreVersion 比最新已發佈主程式新       → wait-core（等主程式發版後再補發，留 notice）
  沒有 RELEASE_NOTES.md 對應段落            → missing-notes（錯誤）
  其他                                      → release
"""
import argparse
import json
import os
import re
import subprocess
import sys

SEMVER = re.compile(r"^\d+\.\d+\.\d+$")
NOTES_HEADING = re.compile(r"^##\s+v?(\d+\.\d+\.\d+)\s*$")


def semver_key(v):
    return tuple(int(x) for x in v.split("."))


def _read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def _prop(text, name):
    m = re.search(r"<%s>\s*([^<\s]+)\s*</%s>" % (re.escape(name), re.escape(name)), text)
    return m.group(1) if m else ""


def read_plugins(root="."):
    """回傳 [{id, module, version, min_core}]，沒寫的版號與 minCore 用 plugins/pom.xml 的預設。"""
    parent = os.path.join(root, "plugins", "pom.xml")
    parent_text = _read(parent) if os.path.exists(parent) else ""
    default_version = _prop(parent_text, "syshelper.plugin.version") or "1.0.0"
    default_min = _prop(parent_text, "syshelper.plugin.minCoreVersion") or "0.0.0"
    out = []
    plugins_dir = os.path.join(root, "plugins")
    for name in sorted(os.listdir(plugins_dir)) if os.path.isdir(plugins_dir) else []:
        pom = os.path.join(plugins_dir, name, "pom.xml")
        if not os.path.isfile(pom):
            continue
        text = _read(pom)
        pid = _prop(text, "syshelper.plugin.id")
        if not pid:
            continue
        out.append({
            "id": pid,
            "module": f"plugins/{name}",
            "version": _prop(text, "syshelper.plugin.version") or default_version,
            "min_core": _prop(text, "syshelper.plugin.minCoreVersion") or default_min,
        })
    return out


def release_notes_section(text, version):
    """RELEASE_NOTES.md 最上面一段（第一個 `## <版號>` 標題下）。版號不符或沒有條列回傳 None。"""
    lines = text.splitlines()
    start = None
    for i, line in enumerate(lines):
        m = NOTES_HEADING.match(line.strip())
        if m:
            start = i
            heading = m.group(1)
            break
    if start is None or heading != version:
        return None
    body = []
    for line in lines[start + 1:]:
        if NOTES_HEADING.match(line.strip()) or line.startswith("## "):
            break
        body.append(line.rstrip())
    while body and not body[0].strip():
        body.pop(0)
    while body and not body[-1].strip():
        body.pop()
    bullets = [b for b in body if b.lstrip().startswith(("- ", "* "))]
    if not bullets:
        return None
    return "\n".join(body)


def notes_for(root, module, version):
    path = os.path.join(root, module, "RELEASE_NOTES.md")
    if not os.path.isfile(path):
        return None
    return release_notes_section(_read(path), version)


def plan(plugins, manifest_versions, tags, latest_core, root="."):
    """每個外掛一筆決定：{id, module, version, action, reason, notes}。"""
    tagset = set(tags)
    decisions = []
    for p in plugins:
        d = dict(p, action="", reason="", notes="")
        released = manifest_versions.get(p["id"])
        tag = f"plugin-{p['id']}-v{p['version']}"
        if not SEMVER.match(p["version"]):
            d.update(action="error", reason=f"版號不是 主.次.修：{p['version']}")
        elif released and SEMVER.match(released) and semver_key(p["version"]) <= semver_key(released):
            d.update(action="released", reason=f"plugins.json 已有 {released}")
        elif tag in tagset:
            d.update(action="tag-exists", reason=f"tag {tag} 已存在，不重複發版")
        elif latest_core and SEMVER.match(p["min_core"]) and semver_key(p["min_core"]) > semver_key(latest_core):
            d.update(action="wait-core",
                     reason=f"需要主程式 {p['min_core']} 以上，最新已發佈的是 {latest_core}；等主程式發版後再補發")
        else:
            notes = notes_for(root, p["module"], p["version"])
            if notes is None:
                d.update(action="missing-notes",
                         reason=f"{p['module']}/RELEASE_NOTES.md 最上面沒有 `## {p['version']}` 的繁中條列")
            else:
                d.update(action="release", reason=f"{released or '（清單沒有）'} → {p['version']}", notes=notes)
        decisions.append(d)
    return decisions


def git(*args, cwd="."):
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True).stdout


def base_versions(root, base):
    """base commit 上各外掛 pom 的版號（用 git show，不動工作樹）。"""
    out = {}
    plugins_dir = os.path.join(root, "plugins")
    parent_text = ""
    try:
        parent_text = git("show", f"{base}:plugins/pom.xml", cwd=root)
    except subprocess.CalledProcessError:
        pass
    default_version = _prop(parent_text, "syshelper.plugin.version") or "1.0.0"
    for name in sorted(os.listdir(plugins_dir)):
        try:
            text = git("show", f"{base}:plugins/{name}/pom.xml", cwd=root)
        except subprocess.CalledProcessError:
            continue
        pid = _prop(text, "syshelper.plugin.id")
        if pid:
            out[pid] = _prop(text, "syshelper.plugin.version") or default_version
    return out


def check_notes(root, base):
    """PR 檢查：外掛版號比 base 高，就必須有對應的發版說明。回傳錯誤訊息清單。"""
    before = base_versions(root, base)
    errors = []
    for p in read_plugins(root):
        old = before.get(p["id"])
        if old is None or not SEMVER.match(p["version"]) or not SEMVER.match(old):
            continue
        if semver_key(p["version"]) > semver_key(old):
            if notes_for(root, p["module"], p["version"]) is None:
                errors.append(
                    f"外掛 {p['id']} 版號 {old} → {p['version']}，但 {p['module']}/RELEASE_NOTES.md "
                    f"最上面沒有 `## {p['version']}` 的繁中條列。請在檔案最上方加：\n"
                    f"    ## {p['version']}\n    - 這一版的繁中重點（一行一條，以 - 開頭）")
        elif semver_key(p["version"]) < semver_key(old):
            errors.append(f"外掛 {p['id']} 版號從 {old} 退回 {p['version']}，發版會失敗")
    return errors


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p_plan = sub.add_parser("plan")
    p_plan.add_argument("--root", default=".")
    p_plan.add_argument("--manifest", help="plugins.json 檔案（沒有就當作空清單）")
    p_plan.add_argument("--tags-file", help="每行一個 tag；省略時讀 git tag -l 'plugin-*'")
    p_plan.add_argument("--latest-core", default="", help="最新已發佈主程式版號，例如 v4.4.36 或 4.4.36")
    p_plan.add_argument("--only", default="", help="只處理這個外掛 id")
    p_plan.add_argument("--json-out", help="把決定寫成 JSON")
    p_check = sub.add_parser("check-notes")
    p_check.add_argument("--root", default=".")
    p_check.add_argument("--base", required=True, help="PR 的 base commit")
    p_notes = sub.add_parser("notes")
    p_notes.add_argument("--root", default=".")
    p_notes.add_argument("module")
    p_notes.add_argument("version")
    args = ap.parse_args(argv)

    if args.cmd == "plan":
        manifest = {}
        if args.manifest and os.path.isfile(args.manifest):
            data = json.loads(_read(args.manifest))
            manifest = {e["id"]: e["version"] for e in data.get("plugins", []) if "id" in e and "version" in e}
        if args.tags_file:
            tags = [t.strip() for t in _read(args.tags_file).splitlines() if t.strip()]
        else:
            tags = git("tag", "-l", "plugin-*", cwd=args.root).split()
        plugins = read_plugins(args.root)
        if args.only:
            plugins = [p for p in plugins if p["id"] == args.only]
        decisions = plan(plugins, manifest, tags, args.latest_core.lstrip("v"), args.root)
        for d in decisions:
            print(f"{d['action']:<14} {d['id']} {d['version']}  {d['reason']}")
        if args.json_out:
            with open(args.json_out, "w", encoding="utf-8") as f:
                json.dump(decisions, f, ensure_ascii=False, indent=2)
        bad = [d for d in decisions if d["action"] in ("error", "missing-notes")]
        return 1 if bad else 0

    if args.cmd == "check-notes":
        errors = check_notes(args.root, args.base)
        for e in errors:
            print("::error::" + e.replace("\n", "%0A"))
            print(e, file=sys.stderr)
        if not errors:
            print("外掛發版說明檢查通過")
        return 1 if errors else 0

    if args.cmd == "notes":
        notes = notes_for(args.root, args.module, args.version)
        if notes is None:
            print("找不到這一版的發版說明", file=sys.stderr)
            return 1
        print(notes)
        return 0
    return 2


if __name__ == "__main__":
    sys.exit(main())
