"""動漫試作：皮膚平塗（保留原貼圖極淡的明暗）、腮紅、粗眼線＋眼尾、淡粉唇；眼球畫成動漫大虹膜。全部程序繪製，原創。
python3 skin_paint.py <OUT> <原皮膚貼圖.png>  → <OUT>/tex/skin.png、<OUT>/tex/eye.png"""
import sys, os, numpy as np
from PIL import Image, ImageFilter
OUT, SKIN = sys.argv[1:3]
d = np.load(OUT + '/head_uv.npz')
P, U, M = d['P'], d['U'], d['M']
eyeL, eyeR = d['eyeL'], d['eyeR']
img = Image.open(SKIN).convert('RGB')
W = img.width


def raster(P, U, W, M=None):
    pos = np.full((W, W, 3), np.nan, np.float32)
    mat = np.full((W, W), -1, np.int8)
    for t in range(len(P)):
        uv = U[t].copy(); uv[:, 1] = 1 - uv[:, 1]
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
        ins = (l1 >= -0.03) & (l2 >= -0.03) & (l3 >= -0.03)
        p3 = l1[..., None] * P[t][0] + l2[..., None] * P[t][1] + l3[..., None] * P[t][2]
        sl = (slice(y0, y1 + 1), slice(x0, x1 + 1))
        pos[sl][ins] = p3[ins]
        if M is not None:
            mat[sl][ins] = M[t]
    return pos, mat


# --- 1) 皮膚：平塗的白皙桃膚色，只留原貼圖 15% 的大範圍明暗（模糊後），動漫感
src = np.asarray(img).astype(np.float32) / 255.0
blur = np.asarray(img.filter(ImageFilter.GaussianBlur(W / 64))).astype(np.float32) / 255.0
lum = (blur * np.array([0.299, 0.587, 0.114], np.float32)).sum(-1, keepdims=True)
flat = np.array([250, 214, 192], np.float32) / 255.0
a = flat * (0.88 + 0.12 * lum / max(float(lum.mean()), 1e-3))
a = np.clip(a, 0, 1)
pos, mat = raster(P, U, W, M)
cov = ~np.isnan(pos[..., 0])
X, Y, Z = pos[..., 0], pos[..., 1], pos[..., 2]
front = (Y < (eyeL[1] + 0.02))


def ell(cx, cz, rx, rz, soft=1.0):
    d2 = ((X - cx) / rx) ** 2 + ((Z - cz) / rz) ** 2
    return np.clip(1 - d2, 0, 1) ** soft


def over(rgb, amt):
    global a
    amt = np.where(cov, np.nan_to_num(amt), 0)[..., None]
    a = a * (1 - amt) + np.asarray(rgb, np.float32) / 255.0 * amt


ex = abs(eyeL[0]); ez = eyeL[2]; ey = eyeL[1]
R = 0.0172
for sg in (1, -1):
    c = np.array([sg * ex, ey, ez])
    # 腮紅：大而柔的粉色橢圓（動漫常見）
    over((248, 150, 150), 0.42 * ell(sg * (ex + 0.012), ez - 0.03, 0.026, 0.014, 1.6) * front)
    # 眼線：眼睛開口上緣（離眼球中心 R～R+3.2 mm、在眼睛中心以上），外側加粗並帶一點眼尾
    dx = X - c[0]; dz = Z - c[2]
    # 眼睛一帶在 stage3 放大過（橫 1.3、往上 1.65、往下 1.12），距離換回放大前的球面
    dist = np.sqrt((dx / 1.3) ** 2 + (Y - c[1]) ** 2 + (dz / np.where(dz > 0, 1.65, 1.12)) ** 2)
    outer = np.clip(dx * sg / 0.02, -1, 1)
    up = dz > (-0.001 + 0.004 * np.clip(outer, 0, 1))
    thick = 0.0009 + 0.0011 * np.clip(outer, 0, 1)
    liner = (dist > R - 0.0015) & (dist < R + thick) & up & front & (np.abs(dx) < 0.03)
    over((48, 28, 30), np.where(liner, 0.95, 0.0))
    # 眼尾翹起的一小撇
    wing = ell(sg * (ex + 0.025), ez + 0.006, 0.006, 0.002, 1.0) * front
    over((48, 28, 30), np.clip(wing * 2.5, 0, 0.9))
    # 細眉（原本的眉毛網格太粗，前端隱藏，改畫在皮膚上）：眼睛上方的細弧，眉尾略細
    bx = (X - sg * (ex + 0.002)) / 0.019; bz = (Z - (ez + 0.02)) / 0.0075
    rr = np.sqrt(bx ** 2 + bz ** 2)
    brow = (rr > 0.86) & (rr < 1.0 + 0.04 * (1 - np.clip(bx * sg, 0, 1))) & (bz > 0.15) & front
    over((120, 78, 62), np.where(brow, 0.85, 0.0))
    # 下眼線淡淡一條
    low = (dist > R - 0.0015) & (dist < R + 0.0006) & (dz < -0.009) & front & (np.abs(dx) < 0.016) & (dx * sg > -0.004)
    over((170, 110, 104), np.where(low, 0.3, 0.0))
# 唇：淡櫻花粉
lip = (mat == 2) & cov
over((226, 150, 150), np.where(lip, 0.4, 0.0))
Image.fromarray((np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGB').save(os.path.join(OUT, 'tex', 'skin.png'))

# --- 2) 眼球：依 3D 方向畫動漫大虹膜（直立橢圓、上深下淺、大瞳孔、兩顆高光）
e = np.load(OUT + '/eye_uv.npz')
EW = 512
epos, _ = raster(e['P'], e['U'], EW)
ecov = ~np.isnan(epos[..., 0])
eye = np.ones((EW, EW, 3), np.float32) * np.array([0.97, 0.96, 0.98], np.float32)
for c in (eyeL, eyeR):
    sg = 1 if c[0] > 0 else -1
    v = epos - c
    # 眼球在 stage3 跟著眼睛一帶放大成橢球；換回放大前的球面再算角度，虹膜才會跟著眼睛變大
    v = v / np.array([1.3, 1.0, 1.0], np.float32)
    v[..., 2] = v[..., 2] / np.where(v[..., 2] > 0, 1.65, 1.12)
    n = np.linalg.norm(v, axis=-1) + 1e-9
    mine = ecov & (np.sign(epos[..., 0]) == sg)
    vx, vy, vz = v[..., 0] / n, v[..., 1] / n, v[..., 2] / n
    fwd = -vy
    # 角座標（弧度）：水平 ax、垂直 az，視線稍微往內、往下
    ax = np.arctan2(vx * sg, fwd) + 0.04
    az = np.arctan2(vz, fwd) + 0.05
    IA, IZ = 0.85, 1.0  # 虹膜半寬、半高（弧度）
    r = np.sqrt((ax / IA) ** 2 + (az / IZ) ** 2)
    iris = mine & (r < 1) & (fwd > 0)
    t = np.clip((az + IZ) / (2 * IZ), 0, 1)  # 0 下 → 1 上
    top = np.array([0.20, 0.11, 0.09]); bot = np.array([0.62, 0.36, 0.22])
    col = bot[None, None, :] * (1 - t[..., None]) + top[None, None, :] * t[..., None]
    col = col * (0.85 + 0.15 * np.cos(np.arctan2(az, ax) * 9)[..., None])
    rim = (r > 0.88)
    col = np.where(rim[..., None], np.array([0.12, 0.07, 0.06]), col)
    pupil = (np.sqrt((ax / (0.36 * IA)) ** 2 + (az / (0.38 * IZ)) ** 2) < 1)
    col = np.where(pupil[..., None], np.array([0.08, 0.04, 0.04]), col)
    hl1 = np.sqrt(((ax - 0.36 * IA) / (0.22 * IA)) ** 2 + ((az - 0.4 * IZ) / (0.2 * IZ)) ** 2) < 1
    hl2 = np.sqrt(((ax + 0.3 * IA) / (0.11 * IA)) ** 2 + ((az + 0.45 * IZ) / (0.1 * IZ)) ** 2) < 1
    col = np.where((hl1 | hl2)[..., None], np.array([1.0, 1.0, 1.0]), col)
    eye = np.where(iris[..., None], col, eye)
    # 眼白上緣陰影（上眼瞼投影）
    sh = mine & ~iris & (az > 0.45) & (fwd > 0)
    eye = np.where(sh[..., None], eye * 0.85, eye)
Image.fromarray((np.clip(eye, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGB').save(os.path.join(OUT, 'tex', 'eye.png'))
print('SKINPAINT ok', cov.mean(), 'eye', ecov.mean())
