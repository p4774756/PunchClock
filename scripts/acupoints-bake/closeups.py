#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""#1490 穴位查找：頭臉（正面＋側面）、身體側面、手、腳特寫圖與點位；#1532 加腰臀背面近照；#1837 加肘關節正面／背面與頭頸背面；
#1839 加胸部、腹部、背部、肩關節側面、膝關節正面／背面特寫，背部改由上而下排序，人迎／廉泉上調；
#1841 背部加小腸經肩胛骨一帶的臑俞、曲垣、肩外俞、肩中俞；
#2036 頰車（頭頸側面）上移後移到耳垂下／咬肌隆起，原 (492, 505)；
#1845 廉泉貼近下巴下緣、人迎上移外開（頭臉正面與正面全身圖），肘關節正面換新圖重對 4 穴。
#1861 勞宮上移到遠端掌紋；補秉風（SI12）；背面全身圖頸根到肩胛一帶（大椎、大杼、風門、肺俞、小腸經、肩井、風池、天柱）上移校正，背部特寫小腸經肩胛一帶重排。

可重跑（在 bake.py 之後執行；只改特寫相關欄位，正面／背面的點不動）：
    python3 scripts/acupoints-bake/closeups.py [--debug-dir DIR]

輸入
  - scripts/acupoints-bake/figures/<view>.jpg：特寫原圖（AI 產圖定稿，同一位真人風女生、白底）
  - 本檔 MARKS：在原圖像素座標上逐點手動校正的位置（對照標準取穴位置與講義取穴文字）
輸出（server/src/main/resources/public/meridian-data/）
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
OUT_DIR = os.path.join(ROOT, "server/src/main/resources/public/meridian-data")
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
    ("chest-front", "胸部正面", 480, 640),
    ("abdomen-front", "腹部正面", 480, 640),
    ("upper-back", "背部", 480, 640),
    ("shoulder-side", "肩關節側面", 480, 640),
    ("knee-front", "膝關節正面", 480, 640),
    ("knee-medial", "膝關節內側", 480, 640),
    ("knee-back", "膝關節背面", 480, 640),
]

# 右邊一次顯示的一組圖；選穴時依序找第一組有這個穴位的特寫（body 是最後的退路）。
SETS = [
    ("head", "頭頸特寫", ["head-front", "head-side", "head-back"]),
    ("hand", "手部特寫", ["hand-palm", "hand-back"]),
    ("elbow", "肘部特寫", ["elbow-front", "elbow-back"]),
    ("foot", "足部特寫", ["foot-inner", "foot-top", "foot-outer", "foot-sole"]),
    ("chest", "胸部特寫", ["chest-front"]),
    ("abdomen", "腹部特寫", ["abdomen-front"]),
    ("upper-back", "背部特寫", ["upper-back"]),
    ("shoulder", "肩關節特寫", ["shoulder-side"]),
    ("knee", "膝關節特寫", ["knee-front", "knee-medial", "knee-back"]),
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
    "chest": "chest",
    "abdomen": "abdomen",
    "back": "upper-back",
    "shoulder": "shoulder",
    "knee": "knee",
}

# #1839 部位內穴位順序（依部位清單、詳情快捷列與上一穴／下一穴都照這個走）。
# 其他部位的 codes 已照講義「陸、基準穴」排好；背部把講義的「厥陰俞→膏肓→天宗→肩貞」
# 與背俞穴（大風肺厥心督膈；肝膽脾胃三焦腎）合成一串由上而下：同一節段（T4）的厥陰俞、膏肓、天宗、肩貞相鄰。
REGION_ORDER = {
    "back": ["BL11", "BL12", "BL13", "BL14", "BL43", "SI11", "SI9", "BL15", "BL16", "BL17",
             "BL18", "BL19", "BL20", "BL21", "BL22", "BL23"],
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
        "CV23": [(435, 752)], "ST9": [(372, 772), (498, 772)],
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
        "ST7": [(506, 398)], "ST6": [(470, 470)], "EX-HN5": [(568, 330)],
    },
    "side": {
        "LI15": [(333, 258)], "TE14": [(300, 262)], "LI14": [(325, 362)],
        "GB26": [(380, 512)], "GB30": [(300, 628)], "GB31": [(352, 746)],
        "ST35": [(368, 902)], "GB34": [(330, 945)], "BL58": [(312, 1045)],
        "GB37": [(336, 1078)], "GB39": [(333, 1114)], "BL60": [(305, 1158)],
        "GB40": [(340, 1172)],
    },
    # #1861 勞宮（中指無名指屈指間掌紋上）：握拳時中指尖碰到的地方，在遠端掌紋（感情線）上、第 3、4 掌骨之間偏無名指一點
    # （原本放在掌心偏腕、略偏拇指側）。
    # 少府（屈小指，指尖所對掌紋上）：握拳時小指尖碰到的地方，在遠端掌紋上、第 4、5 掌骨之間，勞宮的尺側、高度相近
    # （原本放在掌心偏腕處、偏低）。
    "hand-palm": {
        "LU9": [(535, 752)], "PC7": [(440, 757)], "HT7": [(350, 757)],
        "PC6": [(440, 925)], "LU7": [(536, 883)], "LU10": [(590, 628)],
        "LU11": [(655, 332)], "PC8": [(464, 452)], "HT8": [(336, 436)],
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
        # #1871 三陰交：原本 (800, 150) 偏前、靠近脛骨前緣，往後移到脛骨內側面後緣（脛骨內側緣後方）；高度仍為內踝尖 (810, 360) 上 3 寸（1 寸約 70px）
        "SP6": [(838, 150)], "SP5": [(745, 405)], "LR4": [(715, 335)],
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
    # 肘關節正面換成自然站姿的真人左臂正面（含肩膀與身側，864×1152，掌心朝前、大拇指在畫面右邊＝橈側、小指在左邊＝尺側）：
    # 肘橫紋由左下往右上微斜，從尺側端（約 x≈336）到橈側端（約 x≈510）；肱二頭肌腱在肘窩中央 x≈428。
    "elbow-front": {
        "HT3": [(345, 629)], "PC3": [(399, 626)], "LU5": [(454, 621)], "LI11": [(503, 616)],
    },
    # 肘關節背面換成正後方看的右肘背面照（864×1152，畫面左邊是背部＝內側）：鷹嘴尖約 (522, 738)。
    # 天井在鷹嘴尖直上約 1 寸的凹陷；小海在鷹嘴內側（畫面左邊）、鷹嘴與肱骨內上髁之間的尺神經溝。
    "elbow-back": {
        "TE10": [(518, 692)], "SI8": [(458, 728)],
    },
    # #1839 胸部正面：前正中線 x≈432，第 4 肋間（乳頭高）y≈500；乳中旁開 4 寸≈170px，1 寸約 42px。
    "chest-front": {
        # 第 4 肋間這一排（膻中、神封、乳中、天池、天谿）原本 y=500 偏低、落在胸罩下緣弧線附近，整排上移到乳頭／胸中段高度 y=454。
        "CV17": [(432, 454)], "KI23": [(348, 454), (516, 454)], "ST17": [(262, 454), (602, 454)],
        "PC1": [(220, 454), (644, 454)],
        # #1871 天谿（乳中向外 2 寸）：原本 (178, 500) 落在軀幹側緣、靠近腋下；此圖軀幹半寬只有約 6 寸，
        # 依 1 寸 42px 外推會貼到側緣，改放在乳中 (262) 與軀幹側緣 (約 160) 的中間，並與天池保持間距。
        "SP18": [(194, 454), (670, 454)],
    },
    # #1839 腹部正面：肚臍 (448, 328)，1 寸約 33px；巨闕臍上 6 寸（劍突下）；肓俞稍外推避免和神闕黏在一起。
    "abdomen-front": {
        "CV14": [(448, 135)], "CV8": [(448, 328)], "KI16": [(420, 328), (476, 328)],
        "ST25": [(382, 328), (514, 328)], "SP15": [(316, 328), (580, 328)],
        "GB26": [(243, 340), (653, 340)],
    },
    # #1839 背部（真人露背，只有一條細細的無肩帶抹胸，不遮肩胛骨與背俞穴）：後正中線 x≈446，
    # 第 1 胸椎約 y≈400、每節約 35px；肩胛骨內緣旁開 3 寸≈108px，旁開 1.5 寸≈54px。
    "upper-back": {
        "BL11": [(392, 417), (500, 417)], "BL12": [(392, 452), (500, 452)],
        "BL13": [(392, 487), (500, 487)], "BL14": [(392, 522), (500, 522)],
        "BL43": [(338, 522), (554, 522)], "SI11": [(330, 555), (562, 555)],
        "SI9": [(250, 515), (640, 515)],
        # #1841／#1861 肩胛骨一帶的小腸經：臑俞在肩貞正上方、腋後紋上方肩胛岡下緣；秉風在天宗正上方、岡上窩中央；
        # 曲垣在岡上窩內側端（平第 2 胸椎棘突下）；肩外俞平第 1 胸椎棘突下、旁開 3 寸；肩中俞平第 7 頸椎棘突下、旁開 2 寸
        # （中線 x≈446，1 寸約 36px，每節脊椎約 35px）。曲垣、肩外俞、肩中俞剛好落在同一條由頸根往外下的斜線上（每節外移 1 寸）。
        "SI10": [(250, 472), (642, 472)], "SI12": [(323, 498), (569, 498)],
        "SI13": [(348, 452), (544, 452)],
        "SI14": [(338, 417), (554, 417)], "SI15": [(374, 382), (518, 382)],
        "BL15": [(392, 557), (500, 557)],
        "BL16": [(392, 592), (500, 592)], "BL17": [(392, 627), (500, 627)],
        "BL18": [(392, 697), (500, 697)], "BL19": [(392, 732), (500, 732)],
        "BL20": [(392, 767), (500, 767)], "BL21": [(392, 802), (500, 802)],
        "BL22": [(392, 837), (500, 837)], "BL23": [(392, 872), (500, 872)],
    },
    # #1839 肩關節側面＝左肩（面朝畫面右邊）：肩峰約 (410, 150)；肩髃在肩峰前下、肩髎在肩峰後下、臑俞在腋後紋直上。
    "shoulder-side": {
        "LI15": [(472, 242)], "TE14": [(330, 250)], "SI10": [(238, 362)],
    },
    # #1839 膝關節正面＝左膝（畫面右邊是外側），髕骨中心約 (450, 585)。
    "knee-front": {
        "ST35": [(523, 686)], "GB34": [(585, 790)],
    },
    # 膝關節內側＝屈膝內側照（864×1152）；畫面右邊是膝蓋前面（髕骨），左邊是膕窩／後面。
    # 曲泉在屈膝橫紋內側端、半腱肌腱前緣；陰谷在曲泉後方（畫面左邊）、半腱肌與半膜肌腱之間；
    # 陰陵泉在脛骨內側髁下方、沿脛骨內側後緣的凹陷。陰陵泉、曲泉原本在膝關節正面擠在腿邊緣，改放到這張。
    "knee-medial": {
        "LR8": [(462, 638)], "KI10": [(428, 648)], "SP9": [(440, 735)],
    },
    # 膝關節背面換成真正的背面照（雙腿後面，864×1152）；沿用原本標點的那一腳＝畫面左邊那腳（本人右腳），
    # 其內側在畫面右邊（靠兩腿之間）。膕窩橫紋 y≈638，橫紋中點 x≈318。
    "knee-back": {
        "BL40": [(318, 638)], "KI10": [(372, 640)],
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


# #1845 正面／背面全身圖上個別手動校正的點（比例座標，蓋掉 bake.py 自動投影的結果）：
# 正面下巴底緣 y≈0.158、胸骨上窩 y≈0.193，廉泉貼下巴下緣、人迎在喉結高度旁開（胸鎖乳突肌前緣）。
BODY_FIX = {
    "front": {
        # 正面全身圖第 4 肋間這一排原本 y≈0.279 偏低、靠近胸罩下緣，整排上移到乳頭／胸中段高度 y=0.2604。
        "CV17": [(0.5009, 0.2604)],
        "KI23": [(0.4788, 0.2604), (0.5234, 0.2604)],
        "ST17": [(0.453, 0.2604), (0.549, 0.2604)],
        "PC1": [(0.4398, 0.2604), (0.5622, 0.2604)],
        "SP18": [(0.4248, 0.2604), (0.5771, 0.2604)],
        "CV23": [(0.5028, 0.1625)],
        "ST9": [(0.4713, 0.1667), (0.5343, 0.1667)],
    },
}


# #1861 背面全身圖（720×1280）頸根到肩胛一帶整體校正：第 7 頸椎（大椎）約 y≈224，之後每節約 20px（T1 y≈241、T4 y≈301），
# 中線 x≈360.8，旁開 1 寸約 20px。原本這一帶（大椎、大杼、風門、肺俞與小腸經）偏下一至兩節，且風池、天柱疊在中線上。
# 左右對稱的點寫成「旁開 px、y px」，輸出時先右後左（與其他背面的點相同）。
BACK_W, BACK_H, BACK_CX = 720, 1280, 360.8


def back_pair(off, y):
    return [(round((BACK_CX + off) / BACK_W, 4), round(y / BACK_H, 4)),
            (round((BACK_CX - off) / BACK_W, 4), round(y / BACK_H, 4))]


BODY_FIX["back"] = {
    "GV14": [(0.501, round(226 / BACK_H, 4))],
    "BL11": back_pair(31, 241), "BL12": back_pair(28, 260), "BL13": back_pair(25, 280),
    # 肩中俞（C7、旁開 2 寸）→ 肩外俞（T1、3 寸）→ 曲垣（肩胛岡內側端、近肩胛骨內緣）
    "SI15": back_pair(40, 224), "SI14": back_pair(60, 241), "SI13": back_pair(50, 259),
    "SI12": back_pair(70, 283), "SI11": back_pair(70, 310), "SI10": back_pair(107, 262),
    # 肩井在肩上、大椎與肩峰連線中點偏外；風池、天柱原本疊在中線，改回兩側
    "GB21": back_pair(81, 239), "GB20": back_pair(40, 158), "BL10": back_pair(25, 176),
}

# #1861 舊資料沒有的穴位：補在 after 指定的穴位後面（也補進該經絡的穴位清單）。
EXTRA_POINTS = [
    {"after": "SI11", "code": "SI12", "name": "秉風", "zhuyin": "ㄅㄧㄥˇ ㄈㄥ", "meridianId": "SI",
     "handout": "講義外", "loc": "天宗直上，肩胛岡上窩中央，舉臂有凹陷處",
     "fx": "肩胛痠痛、五十肩、肩臂不舉、頸肩僵硬、上肢痠麻"},
]


# #1871 講義文字的明顯錯字（重跑時也套用，避免被舊資料蓋回）：
# 三陰交「內踝除踝上3寸」、光明「外踝除踝上5寸」的「除」應為「尖」；承泣、四白「眼框」應為「眼眶」；
# 氣舍、築賓主治「嘔心」應為「噁心」。
TEXT_FIX = {
    "SP6": {"loc": "內踝尖上3寸，脛骨內側緣後方"},
    "GB37": {"loc": "外踝尖上5寸"},
    "ST1": {"loc": "下眼眶骨中央"},
    "ST2": {"loc": "眼眶骨下緣下1寸"},
    # 太谿主治「卑泄」：依使用者對照講義改為「早洩」。
    "KI3": {"fx": "中暑、腳跟痛、腳踝扭傷、頭昏眼花、早洩、瘦腳踝", "fxLine": "中暑、腳跟痛、腳踝扭傷、頭昏眼花、早洩、瘦腳踝"},
}
# 講義漏列主治的穴位：補上簡短主治（格式同其他穴位），重跑時也不會變回空白。
FX_FILL = {
    "ST17": "禁針禁灸，主要作為胸腹部取穴定位標誌",
    "SP15": "腹痛、腹瀉、便秘、消化不良",
    "BL11": "咳嗽、發熱、頸項強痛、肩背痛",
    "BL15": "心悸、失眠、健忘、胸悶、癲癇",
    "BL16": "心痛、胸悶、腹痛、腹脹、氣喘",
    "BL21": "胃脘痛、嘔吐、腹脹、消化不良",
    "BL22": "腹脹、腸鳴、腹瀉、水腫、腰背強痛",
    "KI23": "咳嗽、氣喘、胸脅脹痛、乳癰、嘔吐",
    "EX-HN4": "眉棱骨痛、目赤腫痛、眼瞼下垂、近視",
    "EX-HN5": "頭痛、偏頭痛、目赤腫痛、牙痛、面癱",
    "GV24+": "頭痛、眩暈、鼻塞、鼻炎、失眠",
}
TEXT_REPLACE = [("嘔心", "噁心")]


def apply_text_fix(data):
    for p in data["points"]:
        for k, v in TEXT_FIX.get(p["code"], {}).items():
            p[k] = v
        if p["code"] in FX_FILL and not str(p.get("fx", "")).strip():
            fx = FX_FILL[p["code"]]
            p["fx"] = fx
            p["fxLine"] = fx if len(fx) <= 30 else fx[:29] + "…"
        for a, b in TEXT_REPLACE:
            for k in ("loc", "fx", "fxLine"):
                if a in p.get(k, ""):
                    p[k] = p[k].replace(a, b)


def add_extra_points(data):
    for ep in EXTRA_POINTS:
        if any(p["code"] == ep["code"] for p in data["points"]):
            continue
        ref = next(p for p in data["points"] if p["code"] == ep["after"])
        fx = ep["fx"]
        pt = {"code": ep["code"], "name": ep["name"], "zhuyin": ep["zhuyin"], "meridianId": ep["meridianId"],
              "meridian": ref["meridian"], "meridianShort": ref["meridianShort"], "handout": ep["handout"],
              "loc": ep["loc"], "fx": fx, "fxLine": fx if len(fx) <= 30 else fx[:29] + "…", "marks": []}
        data["points"].insert(data["points"].index(ref) + 1, pt)
        for m in data["meridians"]:
            if m["id"] == ep["meridianId"] and ep["code"] not in m["codes"]:
                m["codes"].insert(m["codes"].index(ep["after"]) + 1, ep["code"])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--debug-dir")
    args = ap.parse_args()
    path = os.path.join(OUT_DIR, "acupoints.json")
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    add_extra_points(data)
    apply_text_fix(data)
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
        for view, table in BODY_FIX.items():
            if p["code"] in table:
                p["marks"] = [m for m in p["marks"] if m["view"] != view] + [
                    {"view": view, "x": x, "y": y} for (x, y) in table[p["code"]]]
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
    for r in data["regions"]:
        order = REGION_ORDER.get(r["id"])
        if order:
            have = set(r["codes"]) | set(r.get("extraCodes", []))
            if set(order) != have:
                raise SystemExit("%s 排序與穴位不符：%s" % (r["id"], sorted(have ^ set(order))))
            r["codes"] = order
            r.pop("extraCodes", None)
            r.pop("extraTitle", None)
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
