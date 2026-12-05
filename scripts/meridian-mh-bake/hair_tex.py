"""程序生成的貼圖（全部原創，CC0）：髮片 alpha 圖集、頭皮罩徑向髮絲、布料微法線、鞋子變白。#1366
usage: python3 hair_tex.py <outdir>
"""
import sys, os, math
import numpy as np
from PIL import Image, ImageFilter

out = sys.argv[1]
os.makedirs(out, exist_ok=True)
rng = np.random.default_rng(20261205)
PAL = np.array([[58, 37, 28], [76, 49, 36], [96, 63, 45], [116, 77, 54], [138, 94, 66]], float)  # 深棕帶一點栗色


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def card_variant(w=256, h=1024, n_strands=46):
    """一束髮絲：列 0 = 髮尾、列 h-1 = 髮根（glTF 影像座標，Blender 的 v=0 在最下面）。"""
    ys = np.linspace(1.0, 0.0, h)  # f：列 0 → 1（尾）
    X = np.arange(w)[None, :].astype(float)
    col = np.zeros((h, w, 3)); alpha = np.zeros((h, w))
    order = rng.permutation(n_strands)
    for k in order:
        x0 = (k + rng.uniform(0.0, 1.0)) / n_strands * w
        sw = rng.uniform(4.0, 8.0)
        amp = rng.uniform(1.0, 5.0); fr = rng.uniform(1.5, 4.0); ph = rng.uniform(0, 6.28)
        xc = x0 + amp * np.sin(2 * math.pi * fr * ys + ph) * smooth(0.08, 0.5, ys)
        f_end = rng.uniform(0.72, 1.0)
        # 寬度沿長度漸細
        wid = sw * (1 - 0.65 * smooth(f_end - 0.25, f_end, ys))
        d = np.abs(X - xc[:, None]) / np.maximum(wid[:, None], 0.3)
        a = np.clip(1 - d, 0, 1) ** 0.7
        a *= (ys[:, None] <= f_end)
        a *= (1 - smooth(f_end - 0.12, f_end, ys))[:, None] ** 0.5
        base = PAL[rng.integers(1, 4)] * rng.uniform(0.92, 1.1)
        light = 1 + 0.3 * np.exp(-((ys - 0.34) / 0.09) ** 2) + 0.18 * smooth(0.5, 1, ys)  # 假高光帶 + 髮尾略淡
        c = base[None, None, :] * light[:, None, None]
        # 蓋上（over）
        col = col * (1 - a[..., None]) + c * a[..., None]
        alpha = alpha + a * (1 - alpha)
    # 髮根段補滿（深色）
    root = smooth(0.14, 0.04, ys)
    alpha = np.maximum(alpha, root[:, None])
    col = np.where(root[:, None, None] > 0.01, col * (1 - root[:, None, None] * 0.5) + PAL[0] * 0.5 * root[:, None, None], col)
    # 髮根陰影（疊髮時有層次）
    col *= (0.62 + 0.38 * smooth(0.02, 0.35, 1 - ys))[:, None, None]
    # 兩側邊緣羽化
    edge = smooth(0, 7, X) * smooth(0, 7, w - 1 - X)
    alpha = alpha * (0.35 + 0.65 * edge)
    # alpha 閾值化後仍保留抗鋸齒灰階
    alpha = np.clip(alpha * 1.25, 0, 1)
    return np.dstack([np.clip(col, 0, 255), alpha * 255]).astype(np.uint8)


vars_ = [card_variant() for _ in range(4)]
atlas = np.concatenate(vars_, axis=1)
Image.fromarray(atlas, 'RGBA').save(os.path.join(out, 'hair_cards.png'))

# 頭皮罩：圓盤（中心＝頭頂），徑向髮絲
S = 512
yy, xx = np.mgrid[0:S, 0:S]
u = (xx + 0.5) / S * 2 - 1; v = (yy + 0.5) / S * 2 - 1
rho = np.hypot(u, v); ang = np.arctan2(v, u)
n = np.zeros((S, S))
for o, (f, a) in enumerate([(40, 1.0), (90, 0.7), (190, 0.45)]):
    phase = rng.uniform(0, 6.28, 64)
    # 一維雜訊：以角度為軸
    xs = (ang + math.pi) / (2 * math.pi) * f
    i0 = np.floor(xs).astype(int); fr = xs - i0
    tab = rng.random(f + 2)
    n += a * (tab[i0 % f] * (1 - fr) + tab[(i0 + 1) % f] * fr)
n /= 2.15
base = np.array([62, 40, 30]) + (np.array([112, 74, 52]) - np.array([62, 40, 30])) * n[..., None]
base *= (0.7 + 0.5 * smooth(0.0, 0.5, 1 - rho))[..., None]  # 頭頂略亮、髮線略暗
base *= (1 + 0.25 * np.exp(-((rho - 0.38) / 0.1) ** 2))[..., None]  # 一圈假高光
Image.fromarray(np.clip(base, 0, 255).astype(np.uint8), 'RGB').save(os.path.join(out, 'hair_cap.png'))

# 布料微法線（可無縫平鋪）：細針織紋
T = 256
t = np.arange(T) / T
U, V = np.meshgrid(t, t)
hgt = 0.5 * np.sin(2 * math.pi * U * 32) * 0.6 + 0.4 * np.sin(2 * math.pi * (V * 32 + 0.5 * np.sin(2 * math.pi * U * 32)))
gx = np.gradient(hgt, axis=1) * T / 32 * 0.35
gy = np.gradient(hgt, axis=0) * T / 32 * 0.35
nz = np.ones_like(gx)
L = np.sqrt(gx ** 2 + gy ** 2 + nz ** 2)
nm = np.dstack([-gx / L, -gy / L, nz / L]) * 0.5 + 0.5
Image.fromarray((nm * 255).astype(np.uint8), 'RGB').save(os.path.join(out, 'fabric_n.png'))
print('textures ->', out)

# 鞋子變白：MakeHuman shoes05 的灰白球鞋貼圖 → 白色球鞋（保留鞋面孔洞與縫線的明暗、綠點與黑線壓成淺灰）
import glob
sh = sys.argv[2] if len(sys.argv) > 2 else None
if sh and os.path.exists(sh):
    im = np.asarray(Image.open(sh).convert('RGB')).astype(np.float32) / 255.0
    lum = (im * np.array([0.299, 0.587, 0.114], np.float32)).sum(-1, keepdims=True)
    # 把亮度壓到 0.62–1.0，帶一點點冷白
    out_ = 0.62 + 0.38 * np.clip(lum, 0, 1) ** 0.8
    out_ = out_ * np.array([1.0, 1.0, 1.02], np.float32)
    Image.fromarray((np.clip(out_, 0, 1) * 255).astype(np.uint8), 'RGB').save(os.path.join(out, 'shoes.png'))
    print('shoes whitened')
