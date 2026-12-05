"""#1366：皮膚貼圖調色＋韓系自然妝（腮紅、眼影、唇色），全部程序繪製，原創。
python3 skin_paint.py <OUT> <原皮膚貼圖.png>  → <OUT>/tex/skin.png"""
import sys, os, numpy as np
from PIL import Image
OUT, SKIN = sys.argv[1:3]
d = np.load(OUT + '/head_uv.npz')
P, U, M = d['P'], d['U'], d['M']
eyeL, eyeR = d['eyeL'], d['eyeR']
img = Image.open(SKIN).convert('RGB')
W = img.width
a = np.asarray(img).astype(np.float32) / 255.0
# --- 1) 全圖調色：降一點橘調飽和、提亮、偏粉白（參考圖的白皙冷暖適中膚色）
lum = (a * np.array([0.299, 0.587, 0.114], np.float32)).sum(-1, keepdims=True)
a = lum + (a - lum) * 0.86
a = a * np.array([1.045, 1.015, 1.0], np.float32)
a = np.clip(a, 0, 1) ** 0.88
# --- 2) 位置圖：UV 像素 → 3D 座標
pos = np.full((W, W, 3), np.nan, np.float32)
mat = np.full((W, W), -1, np.int8)
for t in range(len(M)):
    uv = U[t].copy(); uv[:, 1] = 1 - uv[:, 1]   # 影像座標 v 向下
    px = uv * W
    x0, y0 = np.floor(px.min(0)).astype(int) - 1; x1, y1 = np.ceil(px.max(0)).astype(int) + 1
    x0, y0 = max(x0, 0), max(y0, 0); x1, y1 = min(x1, W - 1), min(y1, W - 1)
    if x1 < x0 or y1 < y0:
        continue
    gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
    A, B, C = px
    den = (B[1] - C[1]) * (A[0] - C[0]) + (C[0] - B[0]) * (A[1] - C[1])
    if abs(den) < 1e-9:
        continue
    l1 = ((B[1] - C[1]) * (gx - C[0]) + (C[0] - B[0]) * (gy - C[1])) / den
    l2 = ((C[1] - A[1]) * (gx - C[0]) + (A[0] - C[0]) * (gy - C[1])) / den
    l3 = 1 - l1 - l2
    ins = (l1 >= -0.02) & (l2 >= -0.02) & (l3 >= -0.02)
    p3 = l1[..., None] * P[t][0] + l2[..., None] * P[t][1] + l3[..., None] * P[t][2]
    sl = (slice(y0, y1 + 1), slice(x0, x1 + 1))
    pos[sl][ins] = p3[ins]
    mat[sl][ins] = M[t]
cov = ~np.isnan(pos[..., 0])
X, Y, Z = pos[..., 0], pos[..., 1], pos[..., 2]
front = (Y < (eyeL[1] + 0.02))   # 臉的前半
def ell(cx, cz, rx, rz, soft=1.0):
    d2 = ((X - cx) / rx) ** 2 + ((Z - cz) / rz) ** 2
    return np.clip(1 - d2, 0, 1) ** soft
def over(rgb, amt):
    global a
    amt = np.where(cov, amt, 0)[..., None]
    a = a * (1 - amt) + np.asarray(rgb, np.float32) / 255.0 * amt
ex = abs(eyeL[0]); ez = eyeL[2]
for sg in (1, -1):
    # 腮紅：顴骨下方、偏外側，珊瑚粉
    over((232, 118, 120), 0.34 * ell(sg * 0.047, ez - 0.034, 0.03, 0.022, 1.3) * front)
    # 眼影：上眼瞼，玫瑰棕＋外側加深
    over((176, 112, 104), 0.30 * ell(sg * ex * 1.08, ez + 0.006, 0.025, 0.0095, 1.0) * front)
    over((120, 74, 70), 0.20 * ell(sg * ex * 1.45, ez + 0.002, 0.012, 0.008, 1.0) * front)
    # 下睫毛線陰影
    over((150, 96, 90), 0.14 * ell(sg * ex * 1.0, ez - 0.0105, 0.021, 0.0035, 1.0) * front)
# 唇色：材質＝唇的區域，珊瑚紅，邊緣略淡
lip = (mat == 2) & cov
over((196, 108, 114), np.where(lip, 0.55, 0.0))
# 填補沒覆蓋的像素（避免貼圖縫的黑邊）：把畫過的結果只用在 cov，其餘維持調色後原圖
Image.fromarray((np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGB').save(os.path.join(OUT, 'tex', 'skin.png'))
print('SKINPAINT ok', cov.mean())
