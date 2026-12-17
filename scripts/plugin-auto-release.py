#!/usr/bin/env python3
"""#1601 外掛升版後自動發版：判斷哪些外掛該打 tag、檢查發版說明。

子指令：
  plan         依 main 上的 pom、plugins.json、現有 tag、最新主程式版本，決定每個外掛該怎麼辦（只看、不做事）。
  check-notes  CI 用：PR 把外掛的 syshelper.plugin.version 往上加時，plugins/<模組>/RELEASE_NOTES.md
               最上面一段必須是這個版號的繁中條列，否則失敗並提示怎麼補。
  notes        印出某個外掛這一版的 tag 訊息（RELEASE_NOTES.md 最上面一段，不含標題）。
  prune-retired 把 plugins.json 裡列在 scripts/plugins-retired.txt 的外掛移除；有移除時 exit 3，沒變動 exit 0。

判斷（plan）以「狀態」為準，不只看這次合併改了什麼，所以重跑、補發都安全：
  列在 scripts/plugins-retired.txt（已下架）  → retired（不發版，不算錯誤）
  pom 版號 <= plugins.json 裡的版號         → released（已發過，什麼都不做）
  tag plugin-<id>-v<版號> 已存在            → rerun（#1745：tag 已推但 plugins.json 還沒有這版，代表上次發版沒跑完或失敗；
                                              對既有 tag 重新執行 Release plugin，不重打 tag）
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


def read_retired(root="."):
    """scripts/plugins-retired.txt 裡的已下架外掛 id（一行一個，# 之後是註解）。檔案不存在時當作沒有。"""
    path = os.path.join(root, "scripts", "plugins-retired.txt")
    if not os.path.isfile(path):
        return set()
    out = set()
    for line in _read(path).splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            out.add(line.split()[0])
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


def plan(plugins, manifest_versions, tags, latest_core, root=".", retired=None):
    """每個外掛一筆決定：{id, module, version, action, reason, notes}。
    retired 是已下架外掛 id 的集合（scripts/plugins-retired.txt），這些外掛一律 retired、不發版。"""
    tagset = set(tags)
    retired = set(retired or ())
    decisions = []
    for p in plugins:
        d = dict(p, action="", reason="", notes="")
        if p["id"] in retired:
            d.update(action="retired", reason="已下架（scripts/plugins-retired.txt），不自動發版")
            decisions.append(d)
            continue
        released = manifest_versions.get(p["id"])
        tag = f"plugin-{p['id']}-v{p['version']}"
        if not SEMVER.match(p["version"]):
            d.update(action="error", reason=f"版號不是 主.次.修：{p['version']}")
        elif released and SEMVER.match(released) and semver_key(p["version"]) <= semver_key(released):
            d.update(action="released", reason=f"plugins.json 已有 {released}")
        elif tag in tagset:
            # #1745 tag 已推、清單卻還沒有這版（上次 build／上傳失敗或沒跑完）：不重打 tag，只重跑 Release plugin。
            d.update(action="rerun",
                     reason=f"tag {tag} 已存在，但 plugins.json 還沒有這版（{released or '清單沒有此外掛'}）；對既有 tag 重跑 Release plugin")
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


def _show(root, rev, path):
    """rev 上某個檔案的內容；rev 為 None 時讀工作樹。找不到回傳 None。"""
    if rev is None:
        full = os.path.join(root, path)
        return _read(full) if os.path.isfile(full) else None
    try:
        return git("show", f"{rev}:{path}", cwd=root)
    except subprocess.CalledProcessError:
        return None


def versions_at(root, rev):
    """rev（None＝工作樹）上各外掛：id → {module, version}，只看 git 內容，不受目前工作樹影響。"""
    if rev is None:
        return {p["id"]: p for p in read_plugins(root)}
    out = {}
    try:
        names = git("ls-tree", "--name-only", rev, "plugins/", cwd=root).split()
    except subprocess.CalledProcessError:
        return out
    parent_text = _show(root, rev, "plugins/pom.xml") or ""
    default_version = _prop(parent_text, "syshelper.plugin.version") or "1.0.0"
    for path in names:
        text = _show(root, rev, f"{path}/pom.xml")
        pid = _prop(text, "syshelper.plugin.id") if text else ""
        if pid:
            out[pid] = {"id": pid, "module": path,
                        "version": _prop(text, "syshelper.plugin.version") or default_version}
    return out


def check_notes(root, base, head=None):
    """PR 檢查：外掛版號比 base 高，就必須有對應的發版說明。
    head 給 PR 的 head commit 時，只比較 base 與 head 兩邊的內容（不受 CI 的 merge commit、base 之後其他人的合併影響）。
    回傳錯誤訊息清單。"""
    before = versions_at(root, base)
    errors = []
    for pid, p in sorted(versions_at(root, head).items()):
        old = before.get(pid)
        if old is None or not SEMVER.match(p["version"]) or not SEMVER.match(old["version"]):
            continue
        if semver_key(p["version"]) > semver_key(old["version"]):
            text = _show(root, head, f"{p['module']}/RELEASE_NOTES.md")
            if text is None or release_notes_section(text, p["version"]) is None:
                errors.append(
                    f"外掛 {pid} 版號 {old['version']} → {p['version']}，但 {p['module']}/RELEASE_NOTES.md "
                    f"最上面沒有 `## {p['version']}` 的繁中條列。請在檔案最上方加：\n"
                    f"    ## {p['version']}\n    - 這一版的繁中重點（一行一條，以 - 開頭）")
        elif semver_key(p["version"]) < semver_key(old["version"]):
            errors.append(f"外掛 {pid} 版號從 {old['version']} 退回 {p['version']}，發版會失敗")
    return errors


def changed_files(root, base, head=None):
    """base..head 變更的檔案（--no-renames：改名時新舊路徑都列出）。失敗回傳 None。"""
    args = ["diff", "--no-renames", "--name-only", base, head] if head else ["diff", "--no-renames", "--name-only", base]
    try:
        return [f.strip() for f in git(*args, cwd=root).splitlines() if f.strip()]
    except subprocess.CalledProcessError:
        return None


def check_src_bumped(root, base, head=None):
    """PR 檢查：外掛 plugins/<模組>/src/main/ 有改，syshelper.plugin.version 就必須比 base 高，
    而且 RELEASE_NOTES.md 最上面一段要是新版號。只改 src/test/ 不要求升版。回傳錯誤訊息清單。"""
    files = changed_files(root, base, head)
    if files is None:
        return [f"無法比較 {base} 與 PR 的變更檔案，外掛升版檢查沒辦法進行"]
    touched = []
    for f in files:
        parts = f.split("/")
        if len(parts) >= 4 and parts[0] == "plugins" and parts[2] == "src" and parts[3] == "main":
            if parts[1] not in touched:
                touched.append(parts[1])
    if not touched:
        return []
    before = versions_at(root, base)
    after = versions_at(root, head)
    by_module_before = {v["module"]: v for v in before.values()}
    by_module_after = {v["module"]: v for v in after.values()}
    errors = []
    for d in sorted(touched):
        module = f"plugins/{d}"
        p = by_module_after.get(module)
        if p is None:
            continue  # 外掛被移除或改名
        old = by_module_before.get(module)
        ver = p["version"]
        pid = p["id"]
        if not SEMVER.match(ver):
            errors.append(f"外掛 {pid} 的 {module}/pom.xml 版號「{ver}」不是 x.y.z 格式")
            continue
        if old is not None:
            if not SEMVER.match(old["version"]):
                continue
            if semver_key(ver) <= semver_key(old["version"]):
                errors.append(
                    f"外掛 {pid} 改了 {module}/src/main/，但版號沒有往上加（base 是 {old['version']}，現在是 {ver}）。"
                    f"請把 {module}/pom.xml 的 <syshelper.plugin.version> 升版，並在 {module}/RELEASE_NOTES.md 最上方加上新版號的繁中條列")
                continue
        text = _show(root, head, f"{module}/RELEASE_NOTES.md")
        if text is None or release_notes_section(text, ver) is None:
            errors.append(
                f"外掛 {pid} 改了 {module}/src/main/，版號 {ver}，但 {module}/RELEASE_NOTES.md 最上面沒有 `## {ver}` 的繁中條列。"
                f"請在檔案最上方加：\n    ## {ver}\n    - 這一版的繁中重點（一行一條，以 - 開頭）")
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
    p_check.add_argument("--base", required=True, help="PR 的 base commit（通常是 merge-base）")
    p_check.add_argument("--head", help="PR 的 head commit；省略時讀工作樹")
    p_prune = sub.add_parser("prune-retired")
    p_prune.add_argument("--root", default=".")
    p_prune.add_argument("--manifest", required=True, help="plugins.json 檔案")
    p_prune.add_argument("--out", required=True, help="移除已下架外掛後寫到這裡")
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
        decisions = plan(plugins, manifest, tags, args.latest_core.lstrip("v"), args.root, read_retired(args.root))
        for d in decisions:
            print(f"{d['action']:<14} {d['id']} {d['version']}  {d['reason']}")
        if args.json_out:
            with open(args.json_out, "w", encoding="utf-8") as f:
                json.dump(decisions, f, ensure_ascii=False, indent=2)
        bad = [d for d in decisions if d["action"] in ("error", "missing-notes")]
        return 1 if bad else 0

    if args.cmd == "prune-retired":
        # 已下架外掛若還留在線上清單（例如舊 tag 上的 Release plugin 用的是下架前的腳本，補發時把它加回來），
        # 由預設分支上的自動發版流程把它移除。有移除時 exit 3，沒有變動時 exit 0。
        data = json.loads(_read(args.manifest))
        retired = read_retired(args.root)
        plugins = data.get("plugins", [])
        kept = [e for e in plugins if e.get("id") not in retired]
        removed = [e.get("id") for e in plugins if e.get("id") in retired]
        data["plugins"] = kept
        with open(args.out, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
            f.write("\n")
        if removed:
            print("移除已下架外掛：" + "、".join(removed))
            return 3
        print("清單沒有已下架外掛")
        return 0

    if args.cmd == "check-notes":
        errors = check_notes(args.root, args.base, args.head)
        for e in check_src_bumped(args.root, args.base, args.head):
            if e not in errors:
                errors.append(e)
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
