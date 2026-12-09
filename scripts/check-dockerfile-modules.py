#!/usr/bin/env python3
"""#1577 檢查 server/Dockerfile 有沒有 COPY 每個 Maven 模組的 pom.xml。

根 pom 與各層 pom（例如 plugins/pom.xml）列出的每個 <module>，其 pom.xml 都必須出現在
Dockerfile 的 COPY 指令中，否則 Render 建置時 Maven 讀不到 reactor 而失敗。
少了就以非 0 結束並列出缺哪些（GitHub Actions 會顯示成 ::error:: 註解）。

用法：python3 scripts/check-dockerfile-modules.py [repo-root] [Dockerfile 相對路徑]
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

NS = "{http://maven.apache.org/POM/4.0.0}"


def modules_of(pom: Path):
    """回傳這個 pom 直接列出的 module（包含 profile 內的，寧可多檢查）。"""
    root = ET.parse(pom).getroot()
    found = []
    for mods in root.iter(NS + "modules"):
        for m in mods.findall(NS + "module"):
            if m.text and m.text.strip():
                found.append(m.text.strip())
    # 沒有命名空間的 pom 也支援
    for mods in root.iter("modules"):
        for m in mods.findall("module"):
            if m.text and m.text.strip():
                found.append(m.text.strip())
    return found


def all_module_poms(repo: Path):
    """從根 pom 遞迴，回傳所有模組 pom 相對於 repo 的路徑（不含根 pom）。"""
    result = []
    queue = [Path("pom.xml")]
    seen = set()
    while queue:
        rel = queue.pop(0)
        if rel in seen:
            continue
        seen.add(rel)
        pom = repo / rel
        for m in modules_of(pom):
            child = rel.parent / m
            child_pom = child if child.suffix == ".xml" else child / "pom.xml"
            result.append(child_pom)
            if (repo / child_pom).exists():
                queue.append(child_pom)
    return result


def copied_paths(dockerfile: Path):
    """Dockerfile 裡 COPY 指令的來源路徑（略過 --from 與 --chown 等選項）。"""
    text = dockerfile.read_text(encoding="utf-8")
    text = text.replace("\\\n", " ")
    copied = set()
    for line in text.splitlines():
        line = line.strip()
        if not re.match(r"(?i)^COPY\s", line):
            continue
        parts = line.split()[1:]
        if any(p.startswith("--from") for p in parts):
            continue
        args = [p for p in parts if not p.startswith("--")]
        for src in args[:-1]:
            copied.add(src[2:] if src.startswith("./") else src)
    return copied


def main(argv):
    repo = Path(argv[1]) if len(argv) > 1 else Path(".")
    dockerfile = repo / (argv[2] if len(argv) > 2 else "server/Dockerfile")
    poms = all_module_poms(repo)
    copied = copied_paths(dockerfile)
    missing = [str(p) for p in poms if str(p) not in copied]
    shown = argv[2] if len(argv) > 2 else "server/Dockerfile"
    print(f"檢查 {shown}：{len(poms)} 個 Maven 模組 pom")
    for p in poms:
        print(f"  {'ok     ' if str(p) in copied else 'MISSING'} {p}")
    if "pom.xml" not in copied:
        missing.append("pom.xml")
        print("  MISSING pom.xml")
    if missing:
        for p in missing:
            print(f"::error file={shown}::Dockerfile 沒有 COPY {p}（Render 建置會失敗）；請補上 COPY {p} {p}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
