#!/usr/bin/env python3
"""#1746 主程式（SysHelper core）發版說明：從 client/RELEASE_NOTES.md 擷取某個版本的繁中更新說明。

比照外掛的 plugins/<模組>/RELEASE_NOTES.md：每個版本一段，新版放最上面。

    ## 4.4.46

    - 這一版主程式核心的繁中重點（一行一條，以 - 開頭）

只寫主程式核心的變動；外掛的變動在各外掛的 RELEASE_NOTES.md（外掛在「設定 → 外掛」獨立更新）。
用詞保持中性，不能出現「打卡」。

子指令：
  notes <版號>   印出該版本的條列（不含標題），給 gh release create --notes-file 用。
  check <版號>   該版本段落存在、有條列、用詞合規就成功；否則 exit 1 並說明怎麼補。
  top            檢查檔案最上面一段格式正確（CI 用）；印出最上面的版號。
版號可寫 4.4.46 或 v4.4.46。
"""
import argparse
import os
import re
import sys

HEADING = re.compile(r"^##\s+v?(\d+\.\d+\.\d+)\s*$")
BANNED = ("打卡",)
DEFAULT_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "client", "RELEASE_NOTES.md")


def normalize(version):
    v = version.strip()
    v = v[1:] if v.startswith("v") else v
    if not re.match(r"^\d+\.\d+\.\d+$", v):
        raise ValueError(f"版號格式要是 主.次.修（例如 4.4.46 或 v4.4.46）：{version}")
    return v


def sections(text):
    """依序回傳 [(版號, [行...])]，檔案裡由上而下。"""
    out = []
    cur = None
    for line in text.splitlines():
        m = HEADING.match(line.strip())
        if m:
            cur = (m.group(1), [])
            out.append(cur)
        elif line.startswith("## "):
            cur = None  # 不認得的標題：略過這一段
        elif cur is not None:
            cur[1].append(line.rstrip())
    return out


def clean_body(lines):
    body = list(lines)
    while body and not body[0].strip():
        body.pop(0)
    while body and not body[-1].strip():
        body.pop()
    return body


def section_for(text, version):
    """回傳該版本的條列文字；找不到或沒有條列回傳 None。"""
    for ver, lines in sections(text):
        if ver == version:
            body = clean_body(lines)
            if any(b.lstrip().startswith(("- ", "* ")) for b in body):
                return "\n".join(body)
            return None
    return None


def problems(body):
    return [f"說明裡不能出現「{w}」，請改用中性用詞" for w in BANNED if w in body]


def hint(version, path):
    return (f"{path} 找不到 `## {version}` 的繁中條列。發版前請先在 main 的檔案最上方加上：\n"
            f"    ## {version}\n"
            f"    - 這一版主程式核心的繁中重點（一行一條，以 - 開頭；不寫外掛專屬變動）")


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--file", default=DEFAULT_FILE, help="RELEASE_NOTES.md 路徑（預設 client/RELEASE_NOTES.md）")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("top")
    for name in ("notes", "check"):
        sub.add_parser(name).add_argument("version")
    args = ap.parse_args(argv)

    path = os.path.normpath(args.file)
    if not os.path.isfile(path):
        print(f"找不到 {path}", file=sys.stderr)
        return 1
    text = read(path)

    if args.cmd == "top":
        secs = sections(text)
        if not secs:
            print(f"{path} 最上面沒有 `## <版號>` 段落", file=sys.stderr)
            return 1
        ver = secs[0][0]
        body = section_for(text, ver)
        if body is None:
            print(hint(ver, path), file=sys.stderr)
            return 1
        bad = problems(body)
        for b in bad:
            print(f"{ver}：{b}", file=sys.stderr)
        if bad:
            return 1
        print(ver)
        return 0

    try:
        version = normalize(args.version)
    except ValueError as e:
        print(e, file=sys.stderr)
        return 2
    body = section_for(text, version)
    if body is None:
        print(hint(version, path), file=sys.stderr)
        return 1
    bad = problems(body)
    for b in bad:
        print(f"{version}：{b}", file=sys.stderr)
    if bad:
        return 1
    if args.cmd == "notes":
        print(body)
    else:
        print(f"主程式 {version} 的發版說明檢查通過")
    return 0


if __name__ == "__main__":
    sys.exit(main())
