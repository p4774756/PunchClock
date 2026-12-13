#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""#1490 穴位查找：頭臉（正面＋側面）、身體側面、手、腳特寫圖與點位；#1532 加腰臀背面近照；#1837 加肘關節正面／背面與頭頸背面。

可重跑（在 bake.py 之後執行；只改特寫相關欄位，正面／背面的點不動）：
    python3 scripts/acupoints-bake/closeups.py [--debug-dir DIR]

輸入
  - scripts/acupoints-bake/figures/<view>.jpg：特寫原圖（AI 產圖定稿，同一位真人風女生、白底）
  - 本檔 MARKS：在原圖像素座標上逐點手動校正的位置（對照標準取穴位置與講義取穴文字）
輸出（plugins/acupoints/src/main/resources/com/example/plugin/acupoints/）
  - figure-<view>.jpg：壓縮後的特寫圖
  - acupoints.json：加上 views（每張圖）、sets（右邊一次顯示哪幾張）、regionSets（部位 → 預設特寫）
    與每個穴位在特寫圖上的 marks（0～1 比例座標）
同一張圖上的點彼此至少相距 MIN_GAP（圖寬比例），避免擠在一起分不清。
"""
import argparse
import json
import math
import os

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
OUT_DIR = os.path.join(ROOT, "plugins/acupoints/src/main/resources/com/example/plugin/acupoints")
JPEG_Q = 80
MIN_GAP = 0.028

# view id → (說明, 輸出寬, 輸出高)
VIEWS = [
    ("front", "正面", None, None),
    ("back", "背面", None, None),
    ("side", "側面", 540, 960),
    ("head-front", "頭臉正面", 480, 640),
    ("head-side", "頭頸側面", 480, 640),
    ("head-back", "頭頸背面", 480, 640),
    ("hand-palm", "手掌", 480, 640),
    ("hand-back", "手背", 480, 640),
    ("foot-inner", "足內側", 640, 480),
    ("foot-top", "腳背", 480, 640),
    ("foot-outer", "足外側", 640, 480),
    ("foot-sole", "腳底", 480, 640),
    ("low-back", "腰臀背面", 480, 640),
    ("elbow-front", "肘關節正面", 480, 640),
    ("elbow-back", "肘關節背面", 480, 640),
]

# 右邊一次顯示的一組圖；選穴時依序找第一組有這個穴位的特寫（body 是最後的退路）。
SETS = [
    ("head", "頭頸特寫", ["head-front", "head-side", "head-back"]),
    ("hand", "手部特寫", ["hand-palm", "hand-back"]),
    ("elbow", "肘部特寫", ["elbow-front", "elbow-back"]),
    ("foot", "足部特寫", ["foot-inner", "foot-top", "foot-outer", "foot-sole"]),
    ("side", "側面", ["front", "side", "back"]),
    ("lumbar", "腰臀特寫", ["low-back", "back"]),
    ("body", "全身", ["front", "back"]),
]

# 部位 → 預設顯示的那組圖；沒列的部位維持正面＋背面。
REGION_SETS = {
    "head-neck": "head",
    "elbow": "elbow",
    "wrist": "hand",
    "ankle": "foot",
    "hip": "side",
    "waist": "lumbar",
    "buttock": "lumbar",
}

# 原圖像素座標。頭臉正面左右各一點（畫面左邊是本人的右側）；其他特寫只畫看得到的那一側。
MARKS = {
    "head-front": {
        "GV23": [(435, 214)], "GV24": [(435, 246)], "GV24+": [(435, 410)],
        "BL2": [(400, 408), (468, 408)], "EX-HN4": [(349, 410), (517, 408)],
        "GB14": [(349, 364), (517, 362)], "TE23": [(291, 411), (573, 409)],
        "BL1": [(379, 463), (490, 463)], "GB1": [(284, 463), (580, 459)],
        "EX-HN5": [(262, 434), (606, 432)],
        "ST1": [(352, 486), (512, 484)], "ST2": [(352, 520), (512, 518)],
        "SI18": [(305, 545), (563, 543)], "ST3": [(349, 578), (514, 576)],
        "LI20": [(386, 566), (484, 566)], "GV26": [(435, 597)],
        "ST4": [(360, 637), (512, 637)], "CV24": [(435, 690)],
        "ST6": [(312, 628), (560, 626)],
        "CV23": [(435, 785)], "ST9": [(384, 815), (486, 815)],
        "LI18": [(332, 820), (540, 820)], "ST10": [(392, 860), (478, 860)],
        "LI17": [(340, 862), (530, 862)], "CV22": [(440, 912)],
        "ST11": [(405, 905), (475, 905)], "ST12": [(268, 890), (608, 890)],
        "GB21": [(200, 866), (676, 866)],
    },
    # #1837 頭頸背面（正後方）：後正中線 x≈432、後髮際正中 y≈485；1 寸約 30px。
    # 先列在頭頸側面之前，讓後腦／後頸穴位在網頁依部位時預設顯示背面。
    "head-back": {
        "GV16": [(432, 440)], "GV15": [(432, 470)],
        "GB20": [(360, 442), (504, 442)], "BL10": [(386, 474), (478, 474)],
        "GV14": [(432, 682)], "GB21": [(262, 692), (602, 692)],
    },
    "head-side": {
        "GV20": [(420, 100)], "GV16": [(290, 466)], "GV15": [(300, 498)],
        "BL10": [(336, 508)], "GB20": [(358, 470)],
        "GB21": [(356, 712)], "TE17": [(406, 458)],
        "TE21": [(459, 371)], "SI19": [(463, 398)], "GB2": [(462, 425)],
        "ST7": [(506, 398)], "ST6": [(492, 505)], "EX-HN5": [(568, 330)],
    },
    "side": {
        "LI15": [(333, 258)], "TE14": [(300, 262)], "LI14": [(325, 362)],
        "GB26": [(380, 512)], "GB30": [(300, 628)], "GB31": [(352, 746)],
        "ST35": [(368, 902)], "GB34": [(330, 945)], "BL58": [(312, 1045)],
        "GB37": [(336, 1078)], "GB39": [(333, 1114)], "BL60": [(305, 1158)],
        "GB40": [(340, 1172)],
    },
    "hand-palm": {
        "LU9": [(535, 752)], "PC7": [(440, 757)], "HT7": [(350, 757)],
        "PC6": [(440, 925)], "LU7": [(536, 883)], "LU10": [(590, 628)],
        "LU11": [(655, 332)], "PC8": [(468, 548)], "HT8": [(318, 535)],
        "HT9": [(298, 212)], "PC9": [(422, 44)],
    },
    "hand-back": {
        "LI5": [(538, 756)], "TE4": [(432, 760)], "SI5": [(342, 762)],
        "SI6": [(382, 805)], "TE5": [(432, 930)], "LI4": [(550, 565)],
        "LI1": [(527, 114)], "TE1": [(331, 110)], "SI1": [(258, 222)],
        "LU11": [(662, 334)],
    },
    # #1564 足內側＝左腳內側（腳趾朝左、大趾在前、足弓與內踝可見）；足外側＝左腳外側（腳趾朝右、小趾在前、外踝可見）。
    # 內踝尖約在 (810, 360)、外踝尖約在 (385, 470)；1 寸約 70px。腿太短放不下的高處穴（築賓、光明、飛揚）貼上緣依序排。
    "foot-inner": {
        "KI3": [(865, 365)], "KI7": [(890, 225)], "KI9": [(905, 40)],
        "SP6": [(800, 150)], "SP5": [(745, 405)], "LR4": [(715, 335)],
        "SP4": [(600, 590)], "SP1": [(240, 672)],
    },
    "foot-outer": {
        "BL60": [(290, 450)], "GB40": [(440, 505)], "ST41": [(565, 415)],
        "GB39": [(375, 250)], "GB37": [(375, 100)], "BL58": [(265, 45)],
        "BL67": [(922, 663)], "GB44": [(975, 655)], "ST45": [(1018, 622)],
        "ST44": [(975, 618)],
    },
    "foot-top": {
        "ST41": [(456, 343)], "LR4": [(540, 343)], "GB40": [(343, 371)],
        "LR3": [(514, 712)], "ST44": [(428, 890)], "LR1": [(528, 948)],
        "SP1": [(598, 952)], "ST45": [(452, 998)], "GB44": [(334, 934)],
        "BL67": [(286, 872)],
    },
    "foot-sole": {
        "KI1": [(465, 500)],
    },
    # #1837 肘關節正面＝左臂掌心朝前（畫面右邊是拇指／橈側、左邊是小指／尺側），肘橫紋 y≈368、大筋（肱二頭肌腱）x≈432。
    "elbow-front": {
        "LU5": [(470, 368)], "PC3": [(398, 372)], "HT3": [(330, 376)], "LI11": [(526, 362)],
    },
    # 肘關節背面＝左臂後面微屈（畫面右邊是內側／內上髁），鷹嘴尖約在 (446, 576)。
    "elbow-back": {
        "TE10": [(446, 500)], "SI8": [(508, 550)],
    },
    # #1532 腰臀背面：正中線 x≈452；腰帶上緣 y≈428 約當髂嵴（L4），臀溝 y≈790。
    # 旁開 1.5 寸約 62px、3 寸約 116px，依背面全身圖的相對位置換算。
    "low-back": {
        "BL22": [(390, 265), (514, 265)],
        "GV4": [(452, 321)], "BL23": [(390, 321), (514, 321)], "BL52": [(336, 321), (568, 321)],
        "GV3": [(452, 413)],
        "BL28": [(390, 542), (514, 542)], "BL53": [(336, 542), (568, 542)],
        "GB30": [(258, 606), (646, 606)],
        "GV2": [(452, 622)], "BL34": [(422, 619), (482, 619)],
        "BL30": [(393, 619), (511, 619)], "BL54": [(343, 619), (561, 619)],
        "BL36": [(292, 790), (612, 790)],
    },
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--debug-dir")
    args = ap.parse_args()
    path = os.path.join(OUT_DIR, "acupoints.json")
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    by_code = {p["code"]: p for p in data["points"]}
    sizes = {}
    for vid, _cap, ow, oh in VIEWS:
        if ow is None:
            continue
        src = Image.open(os.path.join(HERE, "figures", vid + ".jpg")).convert("RGB")
        sizes[vid] = src.size
        src.resize((ow, oh), Image.LANCZOS).save(
            os.path.join(OUT_DIR, "figure-%s.jpg" % vid), "JPEG", quality=JPEG_Q, optimize=True)
    for p in data["points"]:
        p["marks"] = [m for m in p["marks"] if m["view"] in ("front", "back")]
    problems = []
    for vid, table in MARKS.items():
        w, h = sizes[vid]
        placed = []
        for code, pts in table.items():
            if code not in by_code:
                raise SystemExit("沒有這個穴位：" + code)
            for (x, y) in pts:
                if not (0 <= x < w and 0 <= y < h):
                    raise SystemExit("%s %s 超出圖片" % (vid, code))
                by_code[code]["marks"].append({"view": vid, "x": round(x / w, 4), "y": round(y / h, 4)})
                placed.append((code, x, y))
        for i in range(len(placed)):
            for j in range(i + 1, len(placed)):
                a, b = placed[i], placed[j]
                d = math.hypot(a[1] - b[1], a[2] - b[2]) / w
                if d < MIN_GAP:
                    problems.append("%s：%s 與 %s 太近（%.3f）" % (vid, a[0], b[0], d))
    if problems:
        raise SystemExit("\n".join(problems))
    data["note"] = ("#1462／#1490 由 scripts/acupoints-bake/bake.py 與 closeups.py 產生，勿手改。"
                    "marks 的 x、y 是圖片寬高的比例。")
    data["figures"] = {vid: "figure-%s.jpg" % vid for vid, _c, _w, _h in VIEWS}
    data["views"] = [{"id": vid, "name": cap, "file": "figure-%s.jpg" % vid} for vid, cap, _w, _h in VIEWS]
    data["sets"] = [{"id": sid, "name": name, "views": views} for sid, name, views in SETS]
    data["regionSets"] = REGION_SETS
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    if args.debug_dir:
        os.makedirs(args.debug_dir, exist_ok=True)
        for vid, table in MARKS.items():
            im = Image.open(os.path.join(HERE, "figures", vid + ".jpg")).convert("RGB")
            d = ImageDraw.Draw(im)
            for code, pts in table.items():
                for (x, y) in pts:
                    d.ellipse([x - 6, y - 6, x + 6, y + 6], fill=(220, 30, 30), outline=(255, 255, 255))
                    d.text((x + 8, y - 7), code, fill=(20, 20, 200))
            im.save(os.path.join(args.debug_dir, "debug-%s.png" % vid))
    total = sum(len(v) for t in MARKS.values() for v in t.values())
    print("closeup views=%d marks=%d" % (len(MARKS), total))


if __name__ == "__main__":
    main()
