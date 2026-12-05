"""程序生成的貼圖（全部原創，CC0）：動漫髮束、髮殼（朝丸子頭收攏的髮絲＋天使光圈）、布料微法線、鞋子變白。#1366、動漫試作
usage: python3 hair_tex.py <outdir> [shoes05_diffuse.png]
"""
import sys, os, math
import numpy as np
from PIL import Image, ImageFilter

out = sys.argv[1]
os.makedirs(out, exist_ok=True)
rng = np.random.default_rng(20261205)


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


# 動漫髮束貼圖（動漫試作）：u 繞菱形截面一圈、v 沿髮束（0＝髮根）；平塗深棕＋細髮絲紋＋一條高光帶
BW, BH = 128, 256
u = (np.arange(BW) + 0.5) / BW; v = (np.arange(BH) + 0.5) / BH
U, V = np.meshgrid(u, v)
base = np.array([92, 58, 44], float)
col = np.ones((BH, BW, 3)) * base
lines = 0.5 + 0.5 * np.sin(2 * math.pi * (U * 24 + 0.15 * np.sin(2 * math.pi * V * 2)))
col *= (0.9 + 0.1 * lines)[..., None]
col *= (0.78 + 0.22 * smooth(0.0, 0.35, V))[..., None]   # 髮根略暗
band = np.exp(-((V - 0.3) / 0.05) ** 2) * (0.6 + 0.4 * lines)
col = col + (np.array([196, 150, 128]) - col) * (0.45 * band)[..., None]
img_b = Image.fromarray(np.clip(col, 0, 255).astype(np.uint8), 'RGB')
img_b.transpose(Image.FLIP_TOP_BOTTOM).save(os.path.join(out, 'hair_blade.png'))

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
base = np.array([80, 50, 38]) + (np.array([104, 67, 50]) - np.array([80, 50, 38])) * n[..., None]
base *= (0.85 + 0.2 * smooth(0.0, 0.5, 1 - rho))[..., None]  # 丸子頭附近略亮、髮線略暗
ring = np.exp(-((rho - 0.42) / 0.045) ** 2)
base = base + (np.array([200, 156, 134]) - base) * (0.5 * ring)[..., None]  # 天使光圈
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
