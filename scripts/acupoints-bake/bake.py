#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""#1462 穴位查找外掛：把舊經絡頁的 164 穴轉成平面人形圖座標。

可重跑：
    python3 scripts/acupoints-bake/bake.py [--debug-dir DIR]

輸入
  - 舊資料與舊 3D 模特（#1400 移除前的版本，直接從 git 讀）：
      ff4faf32^:server/src/main/resources/public/js/private-team-2f-acupoints.js
      ff4faf32^:server/src/main/resources/public/assets/private-team/2f/meridian-mh-v1.glb
  - 人形圖原檔：scripts/acupoints-bake/figures/front.jpg、back.jpg（AI 產圖，白底，掌心朝前）

輸出（server/src/main/resources/public/meridian-data/）
  - acupoints.json：穴位、12 區、經絡分類與每個點在圖上的位置（0～1 的比例座標）
  - figure-front.jpg、figure-back.jpg：壓縮後的人形圖

做法：舊座標正交投影（正面看 -z、背面看 +z），再依身體地標分段對應到圖片：
  - 高度：頭頂、承漿、天突、肚臍、膝、踝、腳底分段線性；手臂另用肩、肘、腕、指尖。
  - 左右：依同高度的模特輪廓（軀幹、手臂、腿各自一段）換算到圖片同一段輪廓的相對位置。
  - 舊模特前臂是掌心朝內，圖是掌心朝前，所以肘以下改用前後深度當內外側（拇指側在外）。
  - 正面放前側穴、背面放後側穴（法線 nz）；手臂陰經放正面、陽經放背面。
  - 最後把落在身體外或太靠邊的點往內推到身體裡（點只求大致位置，精確以取穴文字為準）。
"""
import argparse
import io
import json
import os
import re
import struct
import subprocess
import sys

import numpy as np
from PIL import Image
from scipy import ndimage

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
from regions import BACK_SHU, BACK_SHU_TITLE, MERIDIANS, REGIONS  # noqa: E402

OLD_REV = "ff4faf32^"
OLD_JS = "server/src/main/resources/public/js/private-team-2f-acupoints.js"
OLD_GLB = "server/src/main/resources/public/assets/private-team/2f/meridian-mh-v1.glb"
OUT_DIR = os.path.join(ROOT, "server/src/main/resources/public/meridian-data")
OUT_W, OUT_H, JPEG_Q = 540, 960, 80

# 高度地標：模特 y（公尺）→ 原圖 y（720×1280 像素）。
V_BODY = {
    "front": [(1.659, 50), (1.4766, 182), (1.399, 240), (0.995, 500), (0.785, 655), (0.478, 878), (0.057, 1145), (0.0, 1222)],
    "back": [(1.659, 50), (1.4766, 182), (1.399, 240), (0.995, 500), (0.785, 685), (0.478, 866), (0.057, 1128), (0.0, 1205)],
}
V_ARM = {
    "front": [(1.40, 240), (1.35, 262), (1.085, 455), (0.87, 625), (0.70, 722)],
    "back": [(1.40, 240), (1.35, 262), (1.085, 455), (0.87, 625), (0.70, 718)],
}
ARM_MERIDIAN_SIDE = {"LU": "front", "PC": "front", "HT": "front", "LI": "back", "TE": "back", "SI": "back"}
BACK_MERIDIANS = {"BL", "GV", "SI", "TE"}
ELBOW_Y = 1.085
CROTCH_Y = 0.70
INSET_PX = 5  # 點中心至少在身體輪廓內幾個像素（原圖）


def git_show(path, binary=False):
    out = subprocess.run(["git", "show", OLD_REV + ":" + path], cwd=ROOT, check=True, capture_output=True).stdout
    return out if binary else out.decode("utf-8")


def load_points():
    js = git_show(OLD_JS)
    m = re.search(r"export const ACUPOINT_DATA = (\[.*?\n\]);", js, re.S)
    body = re.sub(r",\s*\]$", "]", m.group(1).strip().rstrip(";"))
    return json.loads(body)


def intervals(values, gap):
    values = np.sort(values)
    if len(values) == 0:
        return []
    out = [[values[0], values[0]]]
    for x in values[1:]:
        if x - out[-1][1] > gap:
            out.append([x, x])
        else:
            out[-1][1] = x
    return out


def load_mesh():
    """舊模特的頂點與三角形，換到穴位資料的座標系（資料面朝 -z，等於模型繞 y 轉 180 度）。"""
    b = git_show(OLD_GLB, binary=True)
    n = struct.unpack("<I", b[12:16])[0]
    gl = json.loads(b[20:20 + n])
    blob = b[20 + n + 8:]

    def accessor(i, comps, dtype):
        acc = gl["accessors"][i]
        view = gl["bufferViews"][acc["bufferView"]]
        off = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
        dt = np.dtype(dtype)
        return np.frombuffer(blob[off:off + acc["count"] * comps * dt.itemsize], dtype=dt).reshape(-1, comps)

    verts, tris, base = [], [], 0
    for mesh in gl["meshes"]:
        if mesh.get("name", "").startswith("Human."):  # 髮髻、髮簪不算身體
            continue
        for prim in mesh["primitives"]:
            v = accessor(prim["attributes"]["POSITION"], 3, "<f4").astype(float)
            ia = gl["accessors"][prim["indices"]]
            ctype = {5121: "<u1", 5123: "<u2", 5125: "<u4"}[ia["componentType"]]
            idx = accessor(prim["indices"], 1, ctype).reshape(-1, 3).astype(int)
            verts.append(v)
            tris.append(idx + base)
            base += len(v)
    v = np.concatenate(verts)
    v[:, 0] *= -1
    v[:, 2] *= -1
    return v, np.concatenate(tris)


class ModelProfile:
    """模特正交投影的剪影（每格 RES 公尺）。某高度的 |x| 區段：含 0 的是軀幹，其餘是手臂或腿。"""

    RES = 0.002
    X0, Y0 = -0.40, -0.02

    def __init__(self, mesh):
        from PIL import ImageDraw
        self.v, tri = mesh
        w = int(0.80 / self.RES)
        h = int(1.72 / self.RES)
        canvas = Image.new("1", (w, h), 0)
        d = ImageDraw.Draw(canvas)
        px = (self.v[:, 0] - self.X0) / self.RES
        py = h - (self.v[:, 1] - self.Y0) / self.RES
        for a, b, c in tri:
            d.polygon([(px[a], py[a]), (px[b], py[b]), (px[c], py[c])], fill=1)
        self.sil = np.asarray(canvas, dtype=bool)
        self.h = h

    def parts(self, y):
        row = self.sil[int(round(self.h - (y - self.Y0) / self.RES))]
        xs = np.nonzero(row)[0] * self.RES + self.X0
        half = xs[xs >= -self.RES]
        out = intervals(np.abs(half), self.RES * 1.5)
        return out

    def arm_depth(self, y, inner):
        s = self.v[(np.abs(self.v[:, 1] - y) < 0.02) & (np.abs(self.v[:, 0]) >= inner - 1e-6)]
        return s[:, 2].min(), s[:, 2].max()


class ImageProfile:
    def __init__(self, path):
        rgb = np.asarray(Image.open(path).convert("RGB")).astype(int)
        mask = (rgb.min(2) < 225) | ((rgb.max(2) - rgb.min(2)) > 18)
        mask = ndimage.binary_opening(mask, iterations=1)
        mask = ndimage.binary_fill_holes(mask)
        lab, n = ndimage.label(mask)
        sizes = ndimage.sum(mask, lab, range(1, n + 1))
        self.mask = lab == (1 + int(np.argmax(sizes)))
        self.h, self.w = self.mask.shape
        self.inside = ndimage.distance_transform_edt(self.mask)
        ys, xs = np.nonzero(self.mask[200:700])
        self.cx = float(np.median(xs))

    def segments(self, y):
        y = int(round(min(max(y, 0), self.h - 1)))
        row = self.mask[y]
        segs, x = [], 0
        while x < self.w:
            if row[x]:
                s = x
                while x < self.w and row[x]:
                    x += 1
                if x - s > 3:
                    segs.append((s, x - 1))
            x += 1
        return segs

    def snap(self, x, y):
        """點太靠邊或在身體外時，移到最近、離輪廓至少 INSET_PX 的身體像素。"""
        xi, yi = int(round(x)), int(round(y))
        xi, yi = min(max(xi, 0), self.w - 1), min(max(yi, 0), self.h - 1)
        if self.inside[yi, xi] >= INSET_PX:
            return x, y, 0.0
        ys, xs = np.nonzero(self.inside >= INSET_PX)
        d = (xs - x) ** 2 + (ys - y) ** 2
        k = int(np.argmin(d))
        return float(xs[k]), float(ys[k]), float(np.sqrt(d[k]))


def interp(y, table):
    """分段線性；table 依 y 由大到小排列，超出範圍時沿最外側那段延伸。"""
    for (y0, p0), (y1, p1) in zip(table, table[1:]):
        if y >= y1 or (y1, p1) == table[-1]:
            if y > table[0][0]:
                (y0, p0), (y1, p1) = table[0], table[1]
            return float(p0 + (y - y0) * (p1 - p0) / (y1 - y0))
    return float(table[-1][1])


def side_of(p, pt):
    mid = p["meridianId"]
    nz = pt[5]
    if nz > 0.2:
        return "back"
    if nz < -0.2:
        return "front"
    return "back" if mid in BACK_MERIDIANS else "front"


def classify(model, x, y):
    """依同高度模特剪影判斷點在軀幹、手臂或腿上，並回傳那一段 |x| 區間。"""
    ax = abs(x)
    parts = model.parts(y)
    if not parts:
        return "torso", None
    best = min(parts, key=lambda iv: 0 if iv[0] <= ax <= iv[1] else min(abs(ax - iv[0]), abs(ax - iv[1])))
    if best[0] <= 0.01:
        return "torso", best
    if parts[0][0] > 0.01 and best[0] < 0.2:
        return "leg", best  # 胯下以下，兩腿分開
    return "arm", best


def place(model, img, view, p, pt):
    x, y, z = pt[0], pt[1], pt[2]
    sgn = 1 if x >= 0 else -1
    if view == "back":
        sgn = -sgn
    kind, iv = classify(model, x, y)
    if kind == "arm" and p["meridianId"] in ARM_MERIDIAN_SIDE and y < 1.25:
        view = ARM_MERIDIAN_SIDE[p["meridianId"]]
        sgn = (1 if x >= 0 else -1) * (-1 if view == "back" else 1)
    yi = interp(y, V_ARM[view] if kind == "arm" else V_BODY[view])
    segs = img[view].segments(yi)
    cx = img[view].cx
    if not segs:
        return view, cx, yi, kind
    ax = abs(x)
    if kind == "torso" or iv is None:
        core = [s for s in segs if s[0] <= cx <= s[1]]
        if core:
            half = (core[0][1] - core[0][0]) / 2.0
            ccx = (core[0][0] + core[0][1]) / 2.0
        else:
            half = (segs[-1][1] - segs[0][0]) / 2.0
            ccx = (segs[0][0] + segs[-1][1]) / 2.0
        mhalf = max(iv[1], 1e-3) if iv else 0.2
        xi = ccx - sgn * min(ax / mhalf, 1.0) * half
        return view, xi, yi, kind
    # 手臂與腿：找圖上同一側、最外面（手臂）或最靠中線（腿）的那一段
    want_left = sgn > 0  # 正面：資料 +x 畫在圖左
    side_segs = [s for s in segs if ((s[0] + s[1]) / 2.0 < cx) == want_left and not (s[0] <= cx <= s[1])]
    if kind == "arm":
        t = (ax - iv[0]) / max(iv[1] - iv[0], 1e-3)
        if y < ELBOW_Y:
            zmin, zmax = model.arm_depth(y, iv[0])
            t = (zmax - z) / max(zmax - zmin, 1e-3)  # 前側（拇指側）→ 外側
        t = min(max(t, 0.12), 0.88)
        if not side_segs:
            # 手臂和軀幹在圖上黏在一起（腋下附近）：放在整列輪廓的外緣
            edge = segs[0][0] if want_left else segs[-1][1]
            return view, edge + (8 if want_left else -8), yi, kind
        s = side_segs[0] if want_left else side_segs[-1]
    else:
        t = (ax - iv[0]) / max(iv[1] - iv[0], 1e-3)
        t = min(max(t, 0.1), 0.9)
        legs = [s for s in side_segs if abs((s[0] + s[1]) / 2.0 - cx) < 115]  # 排除同高度的手
        if legs:
            s = max(legs, key=lambda q: q[1] - q[0])
        else:
            core = [q for q in segs if q[0] <= cx <= q[1]]
            if not core:
                return view, cx, yi, kind
            mid = cx
            s = (core[0][0], mid) if want_left else (mid, core[0][1])
    inner, outer = (s[1], s[0]) if want_left else (s[0], s[1])
    return view, inner + t * (outer - inner), yi, kind


def handout_key(group):
    m = re.match(r"講義\s*(\d+)(?:-(\d+))?", group or "")
    if not m:
        return None
    return int(m.group(1)) + (int(m.group(2)) / 10.0 if m.group(2) else 0.0)


def ordered(points):
    by_mid = {}
    for p in points:
        by_mid.setdefault(p["meridianId"], []).append(p)
    out = []
    for mid, _ in MERIDIANS:
        items = by_mid.get(mid, [])
        keys = [handout_key(p["group"]) for p in items]
        nums = [k for k in keys if k is not None]
        sort_keys, prev = [], (min(nums) - 1 if nums else 0)
        for i, k in enumerate(keys):  # 講義外的穴位跟在舊資料前一個穴位後面
            if k is None:
                prev = prev + 0.01
                sort_keys.append(prev)
            else:
                prev = k
                sort_keys.append(k)
        out.extend(p for _, _, p in sorted(zip(sort_keys, range(len(items)), items)))
    return out


def one_line(text, limit=30):
    text = (text or "").strip().replace("\n", " ")
    return text if len(text) <= limit else text[:limit - 1] + "…"


# #1532 左右對稱：同一張圖上的兩點，與中線的距離差超過這個值（圖寬比例）就修成對稱。
SYMMETRY_TOL = 0.01
# 投影結果明顯不對的穴位：x 改用另一個穴位的 x（同一張圖、左右各自對應），y 不變。
# 乳根（ST18）在乳中（ST17）正下方第五肋間，舊投影把左邊那點推到外側；
# 四白（ST2）在承泣（ST1）正下方，舊投影把兩點都放到鼻樑中線。
X_FROM = {"ST18": "ST17", "ST2": "ST1"}


def midline(points, view):
    """中線：這張圖上只有一點的任脈／督脈穴位 x 平均。"""
    xs = [m["x"] for p in points if p["meridianId"] in ("CV", "GV")
          for m in p["marks"] if m["view"] == view and sum(1 for k in p["marks"] if k["view"] == view) == 1]
    return sum(xs) / len(xs)


def fix_symmetry(points, report):
    by_code = {p["code"]: p for p in points}
    for code, src in X_FROM.items():
        for view in ("front", "back"):
            mine = sorted((m for m in by_code[code]["marks"] if m["view"] == view), key=lambda m: m["x"])
            ref = sorted((m for m in by_code[src]["marks"] if m["view"] == view), key=lambda m: m["x"])
            if len(mine) == 2 and len(ref) == 2:
                for m, r in zip(mine, ref):
                    m["x"] = r["x"]
                report.append("%s %s x 改用 %s" % (code, view, src))
    for view in ("front", "back"):
        mid = midline(points, view)
        for p in points:
            ms = sorted((m for m in p["marks"] if m["view"] == view), key=lambda m: m["x"])
            if len(ms) != 2:
                continue
            left, right = ms
            dl, dr = mid - left["x"], right["x"] - mid
            if abs(dl - dr) <= SYMMETRY_TOL and abs(left["y"] - right["y"]) <= SYMMETRY_TOL:
                continue
            d = (dl + dr) / 2
            y = round((left["y"] + right["y"]) / 2, 4)
            report.append("%s %s %s 對稱修正 %.4f/%.4f → %.4f/%.4f" % (
                p["code"], p["name"], view, left["x"], right["x"], mid - d, mid + d))
            left["x"], right["x"] = round(mid - d, 4), round(mid + d, 4)
            left["y"] = right["y"] = y


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--debug-dir", help="另外輸出標好點的除錯圖")
    args = ap.parse_args()

    points = load_points()
    model = ModelProfile(load_mesh())
    img = {v: ImageProfile(os.path.join(HERE, "figures", v + ".jpg")) for v in ("front", "back")}
    by_name = {p["name"]: p for p in points}
    names = {mid: short for mid, short in MERIDIANS}

    report, out_points = [], []
    for p in ordered(points):
        marks = []
        for pt in p["pts"]:
            view0 = side_of(p, pt)
            view, xi, yi, kind = place(model, img, view0, p, pt)
            sx, sy, moved = img[view].snap(xi, yi)
            if moved > 12:
                report.append("%s %s %s %s 往內移 %.0f px" % (p["code"], p["name"], view, kind, moved))
            marks.append({"view": view, "x": round(sx / img[view].w, 4), "y": round(sy / img[view].h, 4)})
        out_points.append({
            "code": p["code"], "name": p["name"], "zhuyin": p["zhuyin"], "meridianId": p["meridianId"],
            "meridian": p["meridian"], "meridianShort": names[p["meridianId"]], "handout": p["group"],
            "loc": p["loc"], "fx": p["fx"], "fxLine": one_line(p["fx"]), "marks": marks,
        })

    fix_symmetry(out_points, report)

    def codes(name_list):
        missing = [n for n in name_list if n not in by_name]
        if missing:
            raise SystemExit("舊資料找不到：" + "、".join(missing))
        return [by_name[n]["code"] for n in name_list]

    regions = []
    for rid, title, name_list in REGIONS:
        r = {"id": rid, "name": title, "codes": codes(name_list)}
        if rid == "back":
            r["extraTitle"] = BACK_SHU_TITLE
            r["extraCodes"] = codes(BACK_SHU)
        regions.append(r)
    previous_meridians = {}
    prev_path = os.path.join(OUT_DIR, "acupoints.json")
    if os.path.exists(prev_path):
        with open(prev_path, encoding="utf-8") as pf:
            previous_meridians = {m["id"]: m for m in json.load(pf).get("meridians", [])}

    meridians = []
    for mid, short in MERIDIANS:
        items = [p for p in out_points if p["meridianId"] == mid]
        mer = {"id": mid, "name": short, "full": items[0]["meridian"], "codes": [p["code"] for p in items]}
        # 重跑時保留既有的經絡主功能摘要（summary），避免被覆蓋掉
        prev = previous_meridians.get(mid)
        if prev and prev.get("summary"):
            mer["summary"] = prev["summary"]
        meridians.append(mer)

    data = {
        "version": 1,
        "note": "#1462 由 scripts/acupoints-bake/bake.py 產生，勿手改。marks 的 x、y 是圖片寬高的比例。",
        "figures": {"front": "figure-front.jpg", "back": "figure-back.jpg"},
        "figureSize": [OUT_W, OUT_H],
        "meridians": meridians,
        "regions": regions,
        "points": out_points,
    }
    os.makedirs(OUT_DIR, exist_ok=True)
    with open(os.path.join(OUT_DIR, "acupoints.json"), "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    for v in ("front", "back"):
        im = Image.open(os.path.join(HERE, "figures", v + ".jpg")).convert("RGB").resize((OUT_W, OUT_H), Image.LANCZOS)
        im.save(os.path.join(OUT_DIR, "figure-%s.jpg" % v), "JPEG", quality=JPEG_Q, optimize=True)

    if args.debug_dir:
        from PIL import ImageDraw
        os.makedirs(args.debug_dir, exist_ok=True)
        for v in ("front", "back"):
            im = Image.open(os.path.join(HERE, "figures", v + ".jpg")).convert("RGB")
            d = ImageDraw.Draw(im)
            for p in out_points:
                for mk in p["marks"]:
                    if mk["view"] != v:
                        continue
                    x, y = mk["x"] * im.width, mk["y"] * im.height
                    d.ellipse([x - 3, y - 3, x + 3, y + 3], fill=(220, 30, 30))
                    d.text((x + 4, y - 6), p["code"], fill=(30, 30, 200))
            im.save(os.path.join(args.debug_dir, "debug-%s.png" % v))
    print("points=%d marks=%d" % (len(out_points), sum(len(p["marks"]) for p in out_points)))
    for line in report:
        print("  " + line)


if __name__ == "__main__":
    main()
