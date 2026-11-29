#!/usr/bin/env python3
"""Bake a skin-only body albedo and 5 swimsuit style masks (R=cloth, G=trim, B=shade).

Uses the same rest-pose UV rasterizer as bake.py. Does not change the mesh
or re-project acupoints. Intermediate files stay in this folder (gitignored).
Final masks are copied to the 2F assets folder by write step / this script.
"""
import io, json, math, os, shutil
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from glb import GLB
from rig import globals_

HERE = os.path.dirname(os.path.abspath(__file__))
os.chdir(HERE)

g = GLB('anime-assistant.glb')
j = g.j
names = {n.get('name'): i for i, n in enumerate(j['nodes'])}
ARM_DEG = 68

def rotz(deg):
    a = math.radians(deg)
    M = np.eye(4)
    M[:3, :3] = [[math.cos(a), -math.sin(a), 0], [math.sin(a), math.cos(a), 0], [0, 0, 1]]
    return M

def rotx(deg):
    a = math.radians(deg)
    M = np.eye(4)
    M[:3, :3] = [[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]]
    return M

extra = {
    names['J_Bip_L_UpperArm']: rotz(ARM_DEG),
    names['J_Bip_R_UpperArm']: rotz(-ARM_DEG),
    names['J_Bip_L_LowerArm']: rotz(6) @ rotx(0),
    names['J_Bip_R_LowerArm']: rotz(-6),
}
G1 = globals_(j, extra)

def jointmats(skin):
    s = j['skins'][skin]
    ibm = g.acc(s['inverseBindMatrices']).reshape(-1, 4, 4).transpose(0, 2, 1)
    return np.array([G1[jn] @ ibm[k] for k, jn in enumerate(s['joints'])])

def skin_xf(J, W, JM):
    return np.einsum('vk,vkab->vab', W, JM[J])

# ---- body skin primitive in rest + posed space
body = None
for n in j['nodes']:
    if 'mesh' not in n:
        continue
    mesh = j['meshes'][n['mesh']]
    JM = jointmats(n['skin'])
    p0 = mesh['primitives'][0]['attributes']
    P = g.acc(p0['POSITION']).astype(np.float64)
    N = g.acc(p0['NORMAL']).astype(np.float64)
    UV = g.acc(p0['TEXCOORD_0'])
    Jt = g.acc(p0['JOINTS_0']).astype(int)
    W = g.acc(p0['WEIGHTS_0']).astype(np.float64)
    W /= W.sum(1, keepdims=True)
    M = skin_xf(Jt, W, JM)
    Pp = np.einsum('vab,vb->va', M[:, :3, :3], P) + M[:, :3, 3]
    for pr in mesh['primitives']:
        mi = pr['material']
        mn = j['materials'][mi]['name']
        if 'Body_00_SKIN' not in mn:
            continue
        idx = g.acc(pr['indices']).reshape(-1, 3)
        body = dict(P=P, Pp=Pp, UV=UV, idx=idx, mi=mi, name=mn)
        break
    if body:
        break
assert body, 'Body_00_SKIN not found'

tex_i = j['materials'][body['mi']]['pbrMetallicRoughness']['baseColorTexture']['index']
img_i = j['textures'][tex_i]['source']
data, _ = g.image(img_i)
src_im = np.array(Image.open(io.BytesIO(data)).convert('RGBA')).astype(np.float64)
H, Wd = src_im.shape[:2]
print('body tex', Wd, H)

# skin colour sampled from an upper-arm area (same as bake.py)
c_ = body['P'][body['idx']].mean(1)
sel = (np.abs(np.abs(c_[:, 0]) - 0.40) < 0.03) & (np.abs(c_[:, 1] - 1.29) < 0.03)
uvs = body['UV'][body['idx'][sel]].mean(1)
px = src_im[(uvs[:, 1] * (H - 1)).astype(int), (uvs[:, 0] * (Wd - 1)).astype(int), :3]
SKIN = np.median(px, 0)
print('skin', SKIN)

# ---------- style occupancy in REST / T-pose coordinates ----------
# 乳中 y≈1.195；上胸 y≈1.23；頸 y≈1.34；髖 y≈0.94；大腿根 y≈0.90
# 手臂從 ax>0.12、y≈1.22 往外，上緣必須收窄。

def _shade(X, Z):
    front = np.clip(0.55 - Z * 2.2, 0, 1)
    wave = 0.5 + 0.5 * np.sin((X * 36 + (Z * 0 + 1) * 20) * np.pi)
    return (0.88 + 0.14 * front) * (0.95 + 0.08 * wave)


def bandeau(x, y, z):
    ax = np.abs(x)
    hw_top = np.where(y >= 1.215, 0.118, 0.132)
    y0, y1 = 1.138, 1.255
    return (y >= y0) & (y <= y1) & (ax <= hw_top), y0, y1, hw_top


def brief(x, y, z, y0=0.845, y1=1.022, front_k=1.15, back_k=0.85, front_w=0.118, back_w=0.124, crotch=0.038):
    ax = np.abs(x)
    in_b = (y >= y0) & (y <= y1)
    t = np.clip((y - y0) / (y1 - y0), 0, 1)
    front_hw = crotch + front_w * (t ** front_k)
    back_hw = crotch + back_w * (t ** back_k)
    hw = np.where(z > 0.0, back_hw, front_hw)
    return in_b & (ax <= hw), y0, y1, hw


def tank_straps(x, y, z):
    """Wide shoulder straps for a sporty crop / tank, not painted onto the arms."""
    ax = np.abs(x)
    # from crop top up over the shoulder cap and down a little on the back
    y0, y1 = 1.245, 1.355
    # strap centreline: ax ≈ 0.072 at y=1.25, ax ≈ 0.095 at y=1.33 (shoulder), then in a tad
    mid = 0.072 + 0.026 * np.clip((y - 1.245) / 0.08, 0, 1)
    mid = np.where(y > 1.325, 0.098 - 0.04 * np.clip((y - 1.325) / 0.03, 0, 1), mid)
    half = 0.022
    return (y >= y0) & (y <= y1) & (ax >= mid - half) & (ax <= mid + half) & (ax <= 0.118)


def halter_straps(x, y, z):
    """Halter: from cup top inward and up to the neck, both front and a thin back tie."""
    ax = np.abs(x)
    y0, y1 = 1.248, 1.365
    # centreline: ax 0.055 at y=1.25 → 0.0 at y=1.36
    t = np.clip((y - 1.248) / (1.365 - 1.248), 0, 1)
    mid = 0.058 * (1 - t ** 0.85)
    half = 0.016 + 0.006 * (1 - t)
    band = (y >= y0) & (y <= y1) & (ax <= mid + half) & (ax >= np.maximum(0, mid - half))
    # front always; on the back only a slim neck tie near the nape (y>1.32, ax small)
    back_ok = (z <= 0.01) | ((y >= 1.325) & (ax <= 0.035))
    return band & back_ok


def high_neck_top(x, y, z):
    """Sleeveless high-neck crop: covers upper chest to neck base, open at the arms."""
    ax = np.abs(x)
    y0, y1 = 1.138, 1.355
    # width: full torso at chest, taper to the neck
    hw = np.where(
        y < 1.255,
        np.where(y >= 1.215, 0.118, 0.132),
        0.118 - 0.072 * np.clip((y - 1.255) / (1.355 - 1.255), 0, 1),
    )
    # sleeveless scye: above 1.26, cut away outer shoulder so arms stay bare
    hw = np.where(y > 1.268, np.minimum(hw, 0.095 - 0.04 * np.clip((y - 1.268) / 0.06, 0, 1)), hw)
    return (y >= y0) & (y <= y1) & (ax <= hw)


def open_back_bodice(x, y, z, top, bottoms):
    """One-piece: solid front; modest U-open back; solid waist and straps stay."""
    ax = np.abs(x)
    one = top | bottoms
    # fill the midriff on the front (and sides) so it is a true one-piece
    mid = (y > 1.022) & (y < 1.138) & (ax <= 0.128)
    one = one | mid
    # shoulder straps so the open back has something to hang from
    one = one | tank_straps(x, y, z)
    # U-shaped opening on the back only: mid/upper back, leave a waist band and sides
    open_y = (y >= 1.045) & (y <= 1.285)
    open_x = ax <= (0.062 + 0.018 * np.clip((y - 1.045) / 0.16, 0, 1))  # slightly wider higher up
    hole = (z > 0.01) & open_y & open_x
    return one & ~hole


def style_A(x, y, z):
    top, y0t, y1t, hwt = bandeau(x, y, z)
    bot, y0b, y1b, hwb = brief(x, y, z)
    cloth = top | bot
    ax = np.abs(x)
    top_edge = top & ((y > y1t - 0.012) | (y < y0t + 0.012))
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    waist_edge = bot & (y > y1b - 0.012)
    hem = top_edge | leg_edge | waist_edge
    return cloth, hem


def style_B(x, y, z):
    top, y0t, y1t, hwt = bandeau(x, y, z)
    straps = tank_straps(x, y, z)
    top = top | straps
    # boy shorts: longer legs, less taper, still full crotch coverage
    bot, y0b, y1b, hwb = brief(x, y, z, y0=0.805, y1=1.028, front_k=0.95, back_k=0.75, front_w=0.132, back_w=0.136, crotch=0.048)
    cloth = top | bot
    ax = np.abs(x)
    neck_edge = straps & (y > 1.338)
    top_hem = top & ~straps & (y < y0t + 0.012)
    strap_edge = straps & ((ax > 0.112) | (ax < 0.052) & (y < 1.30))
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    waist_edge = bot & (y > y1b - 0.012)
    hem = neck_edge | top_hem | strap_edge | leg_edge | waist_edge
    return cloth, hem


def style_C(x, y, z):
    top, y0t, y1t, hwt = bandeau(x, y, z)
    bot, y0b, y1b, hwb = brief(x, y, z)
    cloth = open_back_bodice(x, y, z, top, bot)
    ax = np.abs(x)
    # neckline (front bandeau top) + leg + modest back-opening edge
    neck = cloth & (z <= 0.01) & (y > 1.243) & (y < 1.262) & (ax <= 0.12)
    # open-back rim: cloth pixels adjacent in y/x to the hole, on the back
    hole_y = (y >= 1.045) & (y <= 1.285)
    hole_x = ax <= (0.062 + 0.018 * np.clip((y - 1.045) / 0.16, 0, 1))
    back_rim = cloth & (z > 0.01) & hole_y & (ax <= (0.062 + 0.018 * np.clip((y - 1.045) / 0.16, 0, 1) + 0.014))
    # but only a thin rim: also those just outside hole
    back_rim = cloth & (z > 0.01) & (
        ((y > 1.033) & (y < 1.055) & (ax < 0.08))  # lower U
        | ((y > 1.273) & (y < 1.297) & (ax < 0.09))  # upper U
        | (hole_y & (ax > (0.062 + 0.018 * np.clip((y - 1.045) / 0.16, 0, 1) - 0.012))
           & (ax < (0.062 + 0.018 * np.clip((y - 1.045) / 0.16, 0, 1) + 0.016)))
    )
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    hem = neck | back_rim | leg_edge
    return cloth, hem


def style_D(x, y, z):
    top, y0t, y1t, hwt = bandeau(x, y, z)
    straps = halter_straps(x, y, z)
    top = top | straps
    bot, y0b, y1b, hwb = brief(x, y, z)
    cloth = top | bot
    ax = np.abs(x)
    top_hem = top & ~straps & ((y < y0t + 0.012) | ((y > y1t - 0.012) & (y <= y1t + 0.004)))
    strap_edge = straps & (y > 1.348)
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    waist_edge = bot & (y > y1b - 0.012)
    hem = top_hem | strap_edge | leg_edge | waist_edge
    return cloth, hem


def style_E(x, y, z):
    top = high_neck_top(x, y, z)
    # high-waist brief covers the navel (spine bone ~0.99, 關元 0.955)
    bot, y0b, y1b, hwb = brief(x, y, z, y0=0.845, y1=1.095, front_k=1.05, back_k=0.8, front_w=0.122, back_w=0.128, crotch=0.038)
    cloth = top | bot
    ax = np.abs(x)
    neck_edge = top & (y > 1.342)
    # armhole / crop hem
    arm_edge = top & (y > 1.265) & (ax > 0.07) & (ax > (0.095 - 0.04 * np.clip((y - 1.268) / 0.06, 0, 1) - 0.012))
    crop_hem = top & (y < 1.150)
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    waist_edge = bot & (y > y1b - 0.012)  # may sit under the crop; still a defined waist
    hem = neck_edge | arm_edge | crop_hem | leg_edge | waist_edge
    return cloth, hem


STYLES = [('A', style_A), ('B', style_B), ('C', style_C), ('D', style_D), ('E', style_E)]


def dilate_mask(rgba, n=3):
    """Pad cloth/trim/shade out by n pixels to cover UV seams."""
    H, W, _ = rgba.shape
    cur = rgba[:, :, 3] > 0
    col = rgba.copy()
    shifts = ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1))
    for _ in range(n):
        acc = np.zeros_like(col)
        cnt = np.zeros((H, W), np.int32)
        for dy, dx in shifts:
            y0, y1 = max(0, dy), min(H, H + dy)
            x0, x1 = max(0, dx), min(W, W + dx)
            sy0, sy1 = max(0, -dy), min(H, H - dy)
            sx0, sx1 = max(0, -dx), min(W, W - dx)
            m = cur[sy0:sy1, sx0:sx1]
            acc[y0:y1, x0:x1] += col[sy0:sy1, sx0:sx1] * m[..., None]
            cnt[y0:y1, x0:x1] += m
        new = (cnt > 0) & ~cur
        if not new.any():
            break
        col[new] = acc[new] / cnt[new][..., None]
        cur |= new
    col[:, :, 3] = np.where(cur, 255, 0)
    return col


def raster_style(fn):
    mask = np.zeros((H, Wd, 4), dtype=np.float64)
    P, UV, idx = body['P'], body['UV'], body['idx']
    for t in idx:
        uv = UV[t]
        pts = P[t]
        xs = uv[:, 0] * (Wd - 1)
        ys = uv[:, 1] * (H - 1)
        x0, x1 = int(max(0, np.floor(xs.min()))), int(min(Wd - 1, np.ceil(xs.max())))
        y0, y1 = int(max(0, np.floor(ys.min()))), int(min(H - 1, np.ceil(ys.max())))
        den = (xs[1] - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (ys[1] - ys[0])
        if abs(den) < 1e-9:
            continue
        gx, gy = np.meshgrid(np.arange(x0, x1 + 1), np.arange(y0, y1 + 1))
        w1 = ((gx - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (gy - ys[0])) / den
        w2 = ((xs[1] - xs[0]) * (gy - ys[0]) - (gx - xs[0]) * (ys[1] - ys[0])) / den
        w0 = 1 - w1 - w2
        m = (w0 >= -0.02) & (w1 >= -0.02) & (w2 >= -0.02)
        if not m.any():
            continue
        X = w0 * pts[0, 0] + w1 * pts[1, 0] + w2 * pts[2, 0]
        Y = w0 * pts[0, 1] + w1 * pts[1, 1] + w2 * pts[2, 1]
        Z = w0 * pts[0, 2] + w1 * pts[1, 2] + w2 * pts[2, 2]
        c, hm = fn(X, Y, Z)
        c = c & m
        if not c.any():
            continue
        yy, xx = gy[c], gx[c]
        sh = _shade(X[c], Z[c])
        sh = np.where(hm[c], 0.98, sh)
        mask[yy, xx, 0] = 255
        mask[yy, xx, 1] = np.where(hm[c], 255, mask[yy, xx, 1])
        mask[yy, xx, 2] = np.clip(sh * 255, 0, 255)
        mask[yy, xx, 3] = 255
    return dilate_mask(mask, 3)


def fill_skin(im, union):
    out = im.copy()
    # paint SKIN wherever any style will put cloth, plus a small pad
    cur = union.copy()
    shifts = ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1))
    for _ in range(4):
        acc = np.zeros(cur.shape, np.int32)
        for dy, dx in shifts:
            y0, y1 = max(0, dy), min(H, H + dy)
            x0, x1 = max(0, dx), min(Wd, Wd + dx)
            sy0, sy1 = max(0, -dy), min(H, H - dy)
            sx0, sx1 = max(0, -dx), min(Wd, Wd - dx)
            acc[y0:y1, x0:x1] += cur[sy0:sy1, sx0:sx1]
        cur |= acc > 0
    out[cur, :3] = SKIN
    out[cur, 3] = 255
    return out


def preview_style(fn, color, size=512):
    """Crude posed front/back preview for QA."""
    Pp, UV, idx, P = body['Pp'], body['UV'], body['idx'], body['P']
    # front: camera looks from -Z (mesh faces -Z)
    def render(back=False):
        img = np.zeros((size, size, 3), dtype=np.uint8)
        img[:] = 230
        zbuf = np.full((size, size), -1e9 if back else 1e9)
        # tight bbox of posed body
        lo = Pp.min(0)
        hi = Pp.max(0)
        sx = (size - 8) / max(hi[0] - lo[0], hi[1] - lo[1])
        def to_px(xyz):
            x = (xyz[:, 0] - (lo[0] + hi[0]) / 2) * sx + size / 2
            y = (hi[1] - xyz[:, 1]) * sx + 4
            return x, y, xyz[:, 2]
        for t in idx:
            pts = Pp[t]
            # skip sideways-on tris
            n = np.cross(pts[1] - pts[0], pts[2] - pts[0])
            if abs(n[2]) < 1e-10:
                continue
            if (n[2] > 0) != back:  # front faces have n.z < 0 if facing -Z... check both
                pass
            xs, ys, zs = to_px(pts)
            x0, x1 = int(max(0, np.floor(xs.min()))), int(min(size - 1, np.ceil(xs.max())))
            y0, y1 = int(max(0, np.floor(ys.min()))), int(min(size - 1, np.ceil(ys.max())))
            if x1 <= x0 or y1 <= y0:
                continue
            den = (xs[1] - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (ys[1] - ys[0])
            if abs(den) < 1e-9:
                continue
            gx, gy = np.meshgrid(np.arange(x0, x1 + 1), np.arange(y0, y1 + 1))
            w1 = ((gx - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (gy - ys[0])) / den
            w2 = ((xs[1] - xs[0]) * (gy - ys[0]) - (gx - xs[0]) * (ys[1] - ys[0])) / den
            w0 = 1 - w1 - w2
            m = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
            if not m.any():
                continue
            z = w0 * zs[0] + w1 * zs[1] + w2 * zs[2]
            # rest-pose occupancy
            rpts = P[t]
            X = w0 * rpts[0, 0] + w1 * rpts[1, 0] + w2 * rpts[2, 0]
            Y = w0 * rpts[0, 1] + w1 * rpts[1, 1] + w2 * rpts[2, 1]
            Z = w0 * rpts[0, 2] + w1 * rpts[1, 2] + w2 * rpts[2, 2]
            c, hm = fn(X, Y, Z)
            better = m & ((z >= zbuf[y0:y1 + 1, x0:x1 + 1]) if back else (z <= zbuf[y0:y1 + 1, x0:x1 + 1]))
            if not better.any():
                continue
            yy, xx = gy[better], gx[better]
            zbuf[yy, xx] = z[better]
            skin_col = np.array([236, 196, 180], float)
            cloth_col = np.array(color, float)
            trim_col = np.array([245, 250, 252], float)
            cc = c[better]
            hh = hm[better]
            col = np.where(cc[:, None], np.where(hh[:, None], trim_col, cloth_col), skin_col)
            img[yy, xx] = col
        return img
    front = render(False)
    back = render(True)
    out = Image.new('RGB', (size * 2 + 16, size + 8), (245, 245, 245))
    out.paste(Image.fromarray(front), (4, 4))
    out.paste(Image.fromarray(back), (size + 12, 4))
    return out


os.makedirs('swim-masks', exist_ok=True)
os.makedirs('swim-preview', exist_ok=True)
union = np.zeros((H, Wd), dtype=bool)
masks = {}
TEAL = (8, 158, 152)
for key, fn in STYLES:
    print('raster', key, '...')
    m = raster_style(fn)
    masks[key] = m
    union |= m[:, :, 0] > 0
    Image.fromarray(m.clip(0, 255).astype(np.uint8), 'RGBA').save(
        'swim-masks/mask-%s.webp' % key.lower(), quality=95, method=6
    )
    print('  cloth px', int((m[:, :, 0] > 0).sum()), 'trim px', int((m[:, :, 1] > 0).sum()))
    preview_style(fn, TEAL).save('swim-preview/style-%s.png' % key.lower())

# 用已上色的 t09（手臂是皮膚、沒有原衣黑袖）當底，只把泳裝區填成膚色。
# 若從 anime-assistant.glb 原貼圖填，遮罩蓋不到的原衣（黑袖、黑褲）會留下。
base_im = src_im
backup_path = 't09-swimsuit-backup.webp'
if os.path.isfile(backup_path):
    bak = Image.open(backup_path).convert('RGBA')
    if bak.size != (Wd, H):
        bak = bak.resize((Wd, H), Image.Resampling.LANCZOS)
    base_im = np.array(bak).astype(np.float64)
    c_ = body['P'][body['idx']].mean(1)
    sel = (np.abs(np.abs(c_[:, 0]) - 0.40) < 0.03) & (np.abs(c_[:, 1] - 1.29) < 0.03)
    uvs = body['UV'][body['idx'][sel]].mean(1)
    px = base_im[(uvs[:, 1] * (H - 1)).astype(int), (uvs[:, 0] * (Wd - 1)).astype(int), :3]
    SKIN[:] = np.median(px, 0)
    print('skin from backup', SKIN)
else:
    print('no t09 backup, filling over source albedo')

skin_im = fill_skin(base_im, union)
Image.fromarray(skin_im.clip(0, 255).astype(np.uint8)).save('body_skin.webp', quality=92)
print('wrote body_skin.webp and 5 masks')

# also a default A+teal preview of composited body (for write.py default, we keep skin-only)
print('done')
