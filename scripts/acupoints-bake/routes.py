#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""#1841 經絡線：貼合身體輪廓的轉折點（vias）與斷點（breaks）。

可重跑（在 bake.py、closeups.py 之後執行；只改 acupoints.json 的 routes 與 meridians[].branches）：
    python3 scripts/acupoints-bake/routes.py [--debug-dir DIR]

做法
  1. 用 dump-chains.mjs（直接呼叫網頁的 buildRoute）取得每張圖、每條經絡相鄰兩穴的配對。
  2. 對每一對相鄰穴位：若直線全程都在身體裡（離白底邊緣至少 EDGE 像素）就不加轉折點；
     否則在「身體遮罩」上找一條避開邊緣的最短路徑，化簡後存成 vias。繞不過去（得穿過白底）的配對存成 breaks。
  3. MANUAL 蓋掉自動結果：經絡實際循行會繞去別的面（例如膽經繞過後腦）或自動路徑不夠貼身的地方，手動指定
     轉折點（圖片像素座標，只寫畫面左半邊，mirror=True 自動鏡射到右側）或斷點。
輸出：acupoints.json 的 routes[view][經絡] = { vias: {"A>B[@L|@R]": [[x,y],...]}, breaks: ["A>B[@L|@R]"] }（比例座標）。
網頁端 buildRoute 套用 vias／breaks，再用平滑三次貝茲曲線畫出（不再兩點一直線）。
"""
import argparse
import heapq
import json
import math
import os
import subprocess
import sys

import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
OUT_DIR = os.path.join(ROOT, "server/src/main/resources/public/meridian-data")
JSON_PATH = os.path.join(OUT_DIR, "acupoints.json")

BG_MIN = 236     # 三個色版都 >= 這個值視為白底
EDGE = 7         # 直線離邊緣至少這麼多像素才算「在身體裡」
SOFT = 16        # 路徑規劃時，離邊緣不到這麼遠就開始加權
RDP_EPS = 5.0    # 路徑化簡容許誤差（像素）
MAX_OFF = 10     # 路徑得穿過白底超過這麼多像素就斷開
STEP = 2         # 規劃用的縮小倍率

# 兩側對稱的圖：vias 左右各存一份
BILATERAL = ["front", "back", "low-back", "head-front", "head-back", "chest-front", "abdomen-front", "upper-back"]

# 全身經絡 BL 的內外兩條線：內線（BL11～BL35）下到臀溝接大腿後側正中到委中；
# #1845 外線（BL41～BL54）繞過臀外側、沿大腿後外側（委陽方向）下到委中 BL40 與內線會合，之後合成一條到至陰。
def branches_for(mer):
    if mer["id"] != "BL":
        return None
    def num(c):
        return int("".join(ch for ch in c if ch.isdigit()))
    codes = sorted(mer["codes"], key=num)
    main = [c for c in codes if not (41 <= num(c) <= 54)]
    outer = [c for c in codes if 41 <= num(c) <= 54] + ["BL40"]
    return [main, outer]

# 手動：(view, 經絡, "A>B") → {"via": [(x, y), ...], "mirror": bool} 或 {"break": True}
# 座標是 figure-<view>.jpg 的像素座標；只寫畫面左半邊（x < 中線）的那一側，mirror=True 時右側自動以中線鏡射。
MANUAL = {
    # 膽經繞去後腦：頭臉正面看不到 GB14 → GB21 這一段（實際經頭側、後腦風池再到肩井），在這裡斷開不硬連。
    ("head-front", "GB", "GB14>GB21"): {"break": True},
    # 膽經正面：頭側 → 頸側 → 肩 → 脅肋 → 腰側（帶脈），沿身體輪廓走。
    ("front", "GB", "GB14>GB26"): {"via": [(231, 100), (246, 126), (255, 150), (240, 175), (215, 198), (203, 240), (220, 290), (223, 335)]},
    ("front", "GB", "GB26>GB31"): {"via": [(201, 422), (193, 480), (194, 540)]},
    # 三焦經背面：肩髎 → 翳風沿肩頸內側（斜方肌）輪廓往上彎到耳後，不再直線切出肩頸外。
    # #1845 膀胱經外線：秩邊 → 臀外側 → 大腿後外側 → 委陽 → 委中（在承扶／殷門那條內線的外側，不交叉）。
    ("back", "BL", "BL54>BL40"): {"via": [(218, 495), (206, 535), (207, 580), (212, 625), (219, 645)]},
    # #1861 腎經正面：湧泉 → 小腿內側 → 大腿內側（貼內側輪廓、不走腿中央／外側）→ 腹股溝 → 肓俞（臍旁 0.5 寸，貼中線）。
    # 座標是 540×960 圖，約離內側輪廓往內 13px，高處往中線收。
    ("front", "KI", "KI1>KI16"): {"via": [(238, 855), (233, 810), (237, 750), (241, 690), (245, 645), (248, 585),
                                         (251, 532), (258, 488), (262, 442), (265, 405)]},
    ("back", "TE", "TE14>TE17"): {"via": [(205, 197), (236, 181), (252, 160), (254, 140), (246, 122)]},
}


def run_dump(path, curves=False):
    cmd = ["node", os.path.join(HERE, "dump-chains.mjs"), path] + (["--curves"] if curves else [])
    return json.loads(subprocess.check_output(cmd))


class Mask:
    def __init__(self, view):
        im = Image.open(os.path.join(OUT_DIR, "figure-%s.jpg" % view)).convert("RGB")
        a = np.asarray(im).astype(int)
        self.w, self.h = im.size
        bg = a.min(axis=2) >= BG_MIN
        lab, n = ndimage.label(bg)
        if n:
            sizes = ndimage.sum(bg, lab, range(1, n + 1))
            for i, s in enumerate(sizes):
                if s < 400:       # 身體裡的小亮點（高光、白衣服）不算白底
                    bg[lab == i + 1] = False
        self.body = ~bg
        self.dt = ndimage.distance_transform_edt(self.body)
        small = self.dt[::STEP, ::STEP]
        m = np.clip((SOFT - small) / SOFT, 0, 1)
        self.cost = 1.0 + 7.0 * m
        self.cost[small <= 0.5] = 80.0
        self.sh, self.sw = small.shape

    def dist(self, x, y):
        xi = min(max(int(round(x)), 0), self.w - 1)
        yi = min(max(int(round(y)), 0), self.h - 1)
        return self.dt[yi, xi]

    def straight_ok(self, a, b):
        L = math.hypot(b[0] - a[0], b[1] - a[1])
        if L < 20:
            return True
        n = int(L / 2)
        for i in range(n + 1):
            t = i / n
            x = a[0] + (b[0] - a[0]) * t
            y = a[1] + (b[1] - a[1]) * t
            if min(t * L, (1 - t) * L) < 10:
                continue
            if self.dist(x, y) < EDGE:
                return False
        return True

    def route(self, a, b):
        """a、b 為像素座標；回傳 (化簡後的路徑像素點, 穿過白底的長度)。"""
        S = STEP
        sx, sy = int(a[0] // S), int(a[1] // S)
        gx, gy = int(b[0] // S), int(b[1] // S)
        pad = 40 // S
        x0, x1 = max(min(sx, gx) - pad, 0), min(max(sx, gx) + pad, self.sw - 1)
        y0, y1 = max(min(sy, gy) - pad, 0), min(max(sy, gy) + pad, self.sh - 1)
        def hh(x, y):
            return math.hypot(gx - x, gy - y)
        best = {(sx, sy): 0.0}
        prev = {}
        pq = [(hh(sx, sy), 0.0, sx, sy)]
        while pq:
            _f, g, x, y = heapq.heappop(pq)
            if (x, y) == (gx, gy):
                break
            if g > best.get((x, y), 1e18):
                continue
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    if not dx and not dy:
                        continue
                    nx, ny = x + dx, y + dy
                    if nx < x0 or nx > x1 or ny < y0 or ny > y1:
                        continue
                    step = math.hypot(dx, dy) * self.cost[ny, nx]
                    ng = g + step
                    if ng < best.get((nx, ny), 1e18):
                        best[(nx, ny)] = ng
                        prev[(nx, ny)] = (x, y)
                        heapq.heappush(pq, (ng + hh(nx, ny), ng, nx, ny))
        if (gx, gy) not in best:
            return None, 1e9
        path = [(gx, gy)]
        while path[-1] != (sx, sy):
            path.append(prev[path[-1]])
        path.reverse()
        pts = [a] + [((x + 0.5) * S, (y + 0.5) * S) for x, y in path[1:-1]] + [b]
        off = 0.0
        for i in range(len(pts) - 1):
            m = ((pts[i][0] + pts[i + 1][0]) / 2, (pts[i][1] + pts[i + 1][1]) / 2)
            if self.dist(*m) < 1.0:
                off += math.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1])
        return rdp(pts, RDP_EPS), off


def rdp(pts, eps):
    if len(pts) < 3:
        return pts
    a, b = pts[0], pts[-1]
    dmax, idx = -1, 0
    for i in range(1, len(pts) - 1):
        d = seg_dist(pts[i], a, b)
        if d > dmax:
            dmax, idx = d, i
    if dmax > eps:
        return rdp(pts[: idx + 1], eps)[:-1] + rdp(pts[idx:], eps)
    return [a, b]


def seg_dist(p, a, b):
    dx, dy = b[0] - a[0], b[1] - a[1]
    L2 = dx * dx + dy * dy
    if L2 == 0:
        return math.hypot(p[0] - a[0], p[1] - a[1])
    t = max(0, min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / L2))
    return math.hypot(p[0] - (a[0] + t * dx), p[1] - (a[1] + t * dy))


def view_axis(chains_by_mer, w):
    """左右對稱圖的中線 x（像素）：取各經絡兩側鏡像點的中點平均；沒有就用圖寬一半。"""
    xs = []
    for chains in chains_by_mer.values():
        by = {}
        for c in chains:
            for code, (x, y) in zip(c["codes"], c["pts"]):
                by.setdefault(code, {}).setdefault(c["side"], []).append(x)
        for code, d in by.items():
            if "L" in d and "R" in d and d["L"] != d["R"]:
                xs.append((min(d["L"]) + max(d["R"])) / 2 if False else (d["L"][0] + d["R"][0]) / 2)
    return (float(np.median(xs)) if xs else 0.5) * w


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--debug-dir")
    args = ap.parse_args()
    with open(JSON_PATH, encoding="utf-8") as f:
        data = json.load(f)
    data.pop("routes", None)
    for m in data["meridians"]:
        b = branches_for(m)
        if b:
            m["branches"] = b
    with open(JSON_PATH, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    chains = run_dump(JSON_PATH)
    routes = {}
    stats = {"straight": 0, "via": 0, "break": 0, "manual": 0}
    for vid, mers in chains.items():
        mask = Mask(vid)
        W, H = mask.w, mask.h
        axis = view_axis(mers, 1.0) * W if vid in BILATERAL else W / 2
        print("中線 %s x=%.1f" % (vid, axis))
        for mid, chs in mers.items():
            hint = {"vias": {}, "breaks": []}
            for c in chs:
                side = c["side"]
                px = [(x * W, y * H) for x, y in c["pts"]]
                for i in range(len(px) - 1):
                    a, b = px[i], px[i + 1]
                    pair = "%s>%s" % (c["codes"][i], c["codes"][i + 1])
                    key = pair + ("@" + side if side else "")
                    man = MANUAL.get((vid, mid, pair))
                    if man:
                        stats["manual"] += 1
                        if man.get("break"):
                            hint["breaks"].append(key)
                        else:
                            pts = list(man["via"])
                            if side == "R" and man.get("mirror", True):
                                pts = [(2 * axis - x, y) for x, y in pts]
                            hint["vias"][key] = [[round(x / W, 4), round(y / H, 4)] for x, y in pts]
                        continue
                    if mask.straight_ok(a, b):
                        stats["straight"] += 1
                        continue
                    path, off = mask.route(a, b)
                    if path is None or off > MAX_OFF:
                        hint["breaks"].append(key)
                        stats["break"] += 1
                        print("斷開 %s %s %s（穿白底 %.0fpx）" % (vid, mid, key, off))
                        continue
                    vias = path[1:-1]
                    if vias:
                        hint["vias"][key] = [[round(x / W, 4), round(y / H, 4)] for x, y in vias]
                        stats["via"] += 1
            if hint["vias"] or hint["breaks"]:
                hint["breaks"] = sorted(set(hint["breaks"]))
                routes.setdefault(vid, {})[mid] = hint
    data["routes"] = routes
    with open(JSON_PATH, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    print("routes", stats)
    if args.debug_dir:
        draw_debug(args.debug_dir)


def draw_debug(outdir):
    os.makedirs(outdir, exist_ok=True)
    cur = run_dump(JSON_PATH, curves=True)
    for vid, mers in cur.items():
        mask = Mask(vid)
        base = Image.open(os.path.join(OUT_DIR, "figure-%s.jpg" % vid)).convert("RGB")
        W, H = base.size
        for mid, chs in mers.items():
            im = base.copy()
            d = ImageDraw.Draw(im)
            bad = 0
            for c in chs:
                cv = [(x * W, y * H) for x, y in c["curve"]]
                d.line(cv, fill=(255, 0, 0), width=3)
                for k, (x, y) in enumerate(cv):
                    if mask.dist(x, y) < 1.5 and 0 < k < len(cv) - 1:
                        bad += 1
                for (x, y), code in zip(c["pts"], c["codes"]):
                    d.ellipse([x * W - 4, y * H - 4, x * W + 4, y * H + 4], fill=(0, 0, 255))
                    d.text((x * W + 5, y * H - 5), code, fill=(0, 120, 0))
                for (x, y), code in zip(c["path"], [None] * len(c["path"])):
                    pass
            if bad:
                print("白底取樣點 %s %s: %d" % (vid, mid, bad))
            im.save(os.path.join(outdir, "%s__%s.png" % (vid, mid)))


if __name__ == "__main__":
    main()
