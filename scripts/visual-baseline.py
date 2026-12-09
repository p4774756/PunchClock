#!/usr/bin/env python3
"""#1618 主要頁面基準截圖比對。

各模組的 *VisualShotsTest 帶 -Dvisual.out=<資料夾> 時，把固定尺寸、字型、假資料的離屏截圖寫進該資料夾；
這支腳本把它們跟 client/src/test/resources/visual-baseline/ 逐像素比對。

用法：
  python3 scripts/visual-baseline.py compare --actual target/visual/actual --diff target/visual/diff
  python3 scripts/visual-baseline.py update  --actual target/visual/actual   # 一次更新全部基準圖

判斷：每個像素 RGB 任一通道差超過 --channel-tolerance（預設 24）就算不同；不同像素占比超過
--max-ratio（預設 0.002＝0.2%）就失敗，並輸出 diff/<名稱>.png（左基準、中目前、右紅色標出差異）。
基準資料夾的 thresholds.json 可以針對單張圖放寬，例如 {"aquarium-tank.png": 0.01}。
缺基準圖、尺寸不同也算失敗（新加的頁面請跑 update）。
字型只在 CI 固定的 Linux 環境（ubuntu-24.04＋fonts-noto-cjk）比對；其他系統的字型渲染不同，請用 CI 成品更新基準。
"""
import argparse
import json
import os
import shutil
import sys

DEFAULT_BASELINE = os.path.join("client", "src", "test", "resources", "visual-baseline")


def _pngs(d):
    if not os.path.isdir(d):
        return []
    return sorted(n for n in os.listdir(d) if n.lower().endswith(".png"))


def diff_stats(base, cur, channel_tolerance):
    """回傳 (不同像素數, 總像素數, mask)；尺寸不同時回 None。"""
    import numpy as np
    a = np.asarray(base.convert("RGB"), dtype=np.int16)
    b = np.asarray(cur.convert("RGB"), dtype=np.int16)
    if a.shape != b.shape:
        return None
    mask = (np.abs(a - b) > channel_tolerance).any(axis=2)
    return int(mask.sum()), int(mask.size), mask


def write_diff_image(base, cur, mask, path):
    import numpy as np
    from PIL import Image
    a = base.convert("RGB")
    b = cur.convert("RGB")
    w, h = a.size
    marked = (np.asarray(b, dtype=np.uint8) // 3 + 160).astype(np.uint8)
    marked[mask] = [255, 0, 0]
    out = Image.new("RGB", (w * 3 + 8, h), (255, 255, 255))
    out.paste(a, (0, 0))
    out.paste(b, (w + 4, 0))
    out.paste(Image.fromarray(marked), (2 * w + 8, 0))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    out.save(path)


def compare(actual, baseline, diff_dir, channel_tolerance, max_ratio, out=sys.stdout):
    from PIL import Image
    thresholds = {}
    tpath = os.path.join(baseline, "thresholds.json")
    if os.path.isfile(tpath):
        with open(tpath, encoding="utf-8") as f:
            thresholds = json.load(f)
    names = _pngs(actual)
    base_names = set(_pngs(baseline))
    failures = []
    if not names:
        failures.append(f"{actual} 裡沒有任何截圖（-Dvisual.out 沒生效？）")
    for name in names:
        cur = Image.open(os.path.join(actual, name))
        if name not in base_names:
            failures.append(f"{name}：沒有基準圖（新頁面請跑 update）")
            continue
        base = Image.open(os.path.join(baseline, name))
        stats = diff_stats(base, cur, channel_tolerance)
        if stats is None:
            failures.append(f"{name}：尺寸不同（基準 {base.size}，目前 {cur.size}）")
            if diff_dir:
                os.makedirs(diff_dir, exist_ok=True)
                cur.save(os.path.join(diff_dir, name.replace(".png", "-actual.png")))
            continue
        n, total, mask = stats
        ratio = n / total if total else 0.0
        limit = float(thresholds.get(name, max_ratio))
        status = "OK" if ratio <= limit else "FAIL"
        print(f"{status} {name}: {n}/{total} 像素不同（{ratio:.4%}，門檻 {limit:.4%}）", file=out)
        if ratio > limit:
            failures.append(f"{name}：{ratio:.4%} 像素不同，超過門檻 {limit:.4%}")
            if diff_dir:
                write_diff_image(base, cur, mask, os.path.join(diff_dir, name))
    missing = sorted(base_names - set(names))
    for name in missing:
        # 某些截圖只在特定環境產生（例如需要 git）；只提示不失敗。
        print(f"注意 {name}：有基準圖但這次沒有產生", file=out)
    return failures


def update(actual, baseline, out=sys.stdout):
    names = _pngs(actual)
    if not names:
        print(f"{actual} 裡沒有任何截圖", file=out)
        return 1
    os.makedirs(baseline, exist_ok=True)
    for name in names:
        shutil.copyfile(os.path.join(actual, name), os.path.join(baseline, name))
        print(f"更新 {name}", file=out)
    return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("command", choices=["compare", "update"])
    ap.add_argument("--actual", required=True)
    ap.add_argument("--baseline", default=DEFAULT_BASELINE)
    ap.add_argument("--diff", default="")
    ap.add_argument("--channel-tolerance", type=int, default=24)
    ap.add_argument("--max-ratio", type=float, default=0.002)
    args = ap.parse_args(argv)
    if args.command == "update":
        return update(args.actual, args.baseline)
    failures = compare(args.actual, args.baseline, args.diff, args.channel_tolerance, args.max_ratio)
    if failures:
        print("\n基準截圖比對失敗：", file=sys.stderr)
        for f in failures:
            print("- " + f, file=sys.stderr)
        print("\n畫面是刻意改的：用 CI 成品 visual-actual 跑 update 更新基準圖，跟著 PR 一起提交。", file=sys.stderr)
        return 1
    print("基準截圖比對通過")
    return 0


if __name__ == "__main__":
    sys.exit(main())
