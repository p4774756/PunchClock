#!/usr/bin/env python3
"""Bake a skin-only body albedo and swimsuit style masks (R=cloth, G=unused, B=shade).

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


# Downward-facing perineum starts at y≈0.845 (ny≈-1). The inner-thigh *walls*
# of the cleft sit lower, at y≈0.798–0.831, with mostly lateral normals.
# The same 3D groin is also unwrapped onto the left/right thigh UV islands
# (u ≲ 0.39 or u ≳ 0.63). Painting those islands, even above Y_CROTCH, shows
# up as a fabric flap hanging down the inner thigh.
Y_CROTCH = 0.843
# High-cut leg line at the sides (rest-pose metres). Midline stays at Y_CROTCH.
# Front follows the inguinal crease; the side rises toward the iliac; the back
# follows the gluteal fold so the buttocks stay covered and the hem does not
# hang down the posterior thigh toward 殷門 (BL37, y≈0.70).
Y_LEG_FRONT_SIDE = 0.932
Y_LEG_LATERAL = 0.940
Y_LEG_BACK_SIDE = 0.898
AX_LEG = 0.112
# UV u of the central crotch / abdomen island (in 0–1).
U_THIGH_LO = 800 / 2048
U_THIGH_HI = 1300 / 2048


def leg_opening_y(ax, z):
    """Y of the high-cut leg opening: crotch at the midline, rising at the sides."""
    u = np.clip(np.asarray(ax, dtype=np.float64) / AX_LEG, 0.0, 1.0)
    z = np.asarray(z, dtype=np.float64)
    # Front (z≈-0.10) → side (z≈0) → back (z≈0.10), smoothstep blends.
    t_fs = np.clip((z + 0.10) / 0.10, 0.0, 1.0)
    s_fs = t_fs * t_fs * (3.0 - 2.0 * t_fs)
    y_fs = Y_LEG_FRONT_SIDE + (Y_LEG_LATERAL - Y_LEG_FRONT_SIDE) * s_fs
    t_sb = np.clip(z / 0.10, 0.0, 1.0)
    s_sb = t_sb * t_sb * (3.0 - 2.0 * t_sb)
    y_side = y_fs * (1.0 - s_sb) + Y_LEG_BACK_SIDE * s_sb
    return Y_CROTCH + (y_side - Y_CROTCH) * (u ** 0.90)


def crotch_gusset(x, y, z, y_lo=Y_CROTCH, y_hi=0.900, hw_lo=0.016, hw_hi=0.036):
    """Wrap the downward-facing perineum only (front, underside, back)."""
    ax = np.abs(x)
    t = np.clip((y - y_lo) / max(1e-6, y_hi - y_lo), 0, 1)
    hw = hw_lo + (hw_hi - hw_lo) * t
    # Downward crotch verts sit at z≈-0.031 to +0.017 around y≈0.845.
    z_lim = 0.040 + 0.060 * t
    return (y >= y_lo) & (y <= y_hi) & (ax <= hw) & (np.abs(z) <= z_lim)


def brief(x, y, z, y0=0.845, y1=1.022, front_k=1.30, back_k=0.85, front_w=0.118, back_w=0.124, crotch=0.030):
    ax = np.abs(x)
    # High-cut U: midline stays at the downward crotch; the hem follows the
    # inguinal crease, the side of the hip, and the gluteal fold. A y0 below
    # Y_CROTCH (boy shorts, unused on the site) only lowers the outer hem.
    y_edge = leg_opening_y(ax, z)
    if np.isscalar(y0) and y0 < Y_CROTCH:
        u = np.clip(ax / AX_LEG, 0, 1)
        y_edge = Y_CROTCH + (y0 - Y_CROTCH) * (u ** 0.85)
    in_b = (y >= y_edge) & (y <= y1)
    t = np.clip((y - y0) / max(1e-6, y1 - y0), 0, 1)
    front_hw = crotch + front_w * (t ** front_k)
    back_hw = crotch + back_w * (t ** back_k)
    hw = np.where(z > 0.0, back_hw, front_hw)
    gusset = crotch_gusset(x, y, z, y_hi=max(max(y0, Y_CROTCH) + 0.02, 0.900))
    return ((in_b & (ax <= hw)) | gusset), y0, y1, hw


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
    # boy shorts: longer *outer* legs; crotch still stops at the downward perineum
    bot, y0b, y1b, hwb = brief(x, y, z, y0=0.830, y1=1.028, front_k=1.30, back_k=0.85, front_w=0.128, back_w=0.136, crotch=0.030)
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
    # Wider just above the raised hem so the cut reaches the hip side cleanly,
    # without a leftover vertical strip or a hanging back-thigh corner.
    bot, y0b, y1b, hwb = brief(x, y, z, y0=0.845, y1=1.095, front_k=0.55, back_k=0.55, front_w=0.160, back_w=0.166, crotch=0.028)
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


def triangle_top(x, y, z):
    """Triangle bikini cups with full chest coverage, slightly narrower toward the top."""
    ax = np.abs(x)
    y0, y1 = 1.138, 1.255
    t = np.clip((y - y0) / (y1 - y0), 0, 1)
    hw = 0.132 - 0.026 * t
    cups = (y >= y0) & (y <= y1) & (ax <= hw)
    return cups | halter_straps(x, y, z), y0, y1, hw


def side_ties(x, y, z):
    """Hip side-tie bows; stay at the sides, not a thong."""
    ax = np.abs(x)
    bow = (y >= 0.918) & (y <= 0.995) & (ax >= 0.110) & (ax <= 0.158)
    string = (y >= 0.900) & (y <= 1.018) & (ax >= 0.118) & (ax <= 0.136)
    return bow | string


def ruffle_along_y(x, y, y_center, half=0.020, amp=0.010, freq=22.0):
    # 低頻圓弧荷葉，避免鋸齒。
    wave = amp * np.sin(x * freq * np.pi)
    return np.abs(y - (y_center + wave)) <= (half + 0.35 * np.abs(wave))


def x_back_straps(x, y, z):
    """X straps on the back only, from shoulders down to the waist."""
    ax = np.abs(x)
    y0, y1 = 1.028, 1.348
    in_y = (y >= y0) & (y <= y1) & (z > 0.0) & (ax <= 0.118)
    t = np.clip((y - y0) / (y1 - y0), 0, 1)
    half = 0.016
    s1 = np.abs(x - (-0.100 + 0.200 * t)) <= half
    s2 = np.abs(x - (0.100 - 0.200 * t)) <= half
    return in_y & (s1 | s2)


def center_knot(x, y, z):
    """Small gathered knot at the front centre of the bandeau."""
    return (z <= 0.02) & (np.abs(x) <= 0.030) & (y >= 1.180) & (y <= 1.232)


def mini_skirt(x, y, z):
    """Very short skirt over the hips; curved hem so it doesn't look like shorts."""
    ax = np.abs(x)
    y1 = 1.018
    # 中間稍短、兩側較長，看起來像裙襬而不是平口褲。
    y0 = 0.862 - 0.028 * np.clip(ax / 0.14, 0, 1)
    t = np.clip((y1 - y) / np.maximum(0.08, y1 - y0), 0, 1)
    hw = 0.130 + 0.036 * t
    return (y >= y0) & (y <= y1) & (ax <= hw)


def style_F(x, y, z):
    top, y0t, y1t, hwt = triangle_top(x, y, z)
    bot, y0b, y1b, hwb = brief(x, y, z)
    ties = side_ties(x, y, z)
    cloth = top | bot | ties
    ax = np.abs(x)
    top_hem = top & ((y < y0t + 0.012) | ((y > y1t - 0.012) & (y <= y1t + 0.004)))
    strap_edge = top & (y > 1.348)
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    waist_edge = bot & (y > y1b - 0.012)
    tie_edge = ties & (ax > 0.148)
    hem = top_hem | strap_edge | leg_edge | waist_edge | tie_edge
    return cloth, hem


def style_G(x, y, z):
    top, y0t, y1t, hwt = bandeau(x, y, z)
    bot, y0b, y1b, hwb = brief(x, y, z)
    ax = np.abs(x)
    top_ruffle = (ax <= np.maximum(hwt, 0.12) + 0.010) & ruffle_along_y(x, y, y0t - 0.004)
    waist_ruffle = (ax <= 0.132) & ruffle_along_y(x, y, y1b + 0.004, freq=20.0)
    leg_wave = 0.012 * (0.6 + 0.4 * np.sin(y * 22 * np.pi))
    leg_ruffle = (y >= y0b) & (y <= y1b - 0.01) & (ax >= hwb - 0.004) & (ax <= hwb + 0.020 + leg_wave)
    neck_ruffle = (z <= 0.02) & (ax <= 0.124) & ruffle_along_y(x, y, y1t + 0.002, freq=20.0)
    cloth = top | bot | top_ruffle | waist_ruffle | leg_ruffle | neck_ruffle
    hem = top_ruffle | waist_ruffle | leg_ruffle | neck_ruffle
    return cloth, hem


def style_H(x, y, z):
    top, y0t, y1t, hwt = bandeau(x, y, z)
    knot = center_knot(x, y, z)
    straps = x_back_straps(x, y, z)
    bot, y0b, y1b, hwb = brief(x, y, z)
    cloth = top | knot | straps | bot
    ax = np.abs(x)
    top_hem = top & ((y < y0t + 0.012) | ((y > y1t - 0.012) & (y <= y1t + 0.004)))
    knot_edge = knot & (ax > 0.024) & ((y < 1.186) | (y > 1.226))
    strap_edge = straps & ((y > 1.335) | (y < 1.040) | (ax > 0.100))
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    waist_edge = bot & (y > y1b - 0.012)
    hem = top_hem | knot_edge | strap_edge | leg_edge | waist_edge
    return cloth, hem


def style_I(x, y, z):
    """High-leg one-piece with a low open scoop back; seat stays fully covered."""
    top, y0t, y1t, hwt = bandeau(x, y, z)
    # High-cut comes from a steep front taper, not from raising y0 (that left the crotch bare).
    bot, y0b, y1b, hwb = brief(
        x, y, z, y0=0.845, y1=1.024, front_k=1.50, back_k=0.88,
        front_w=0.114, back_w=0.132, crotch=0.030
    )
    ax = np.abs(x)
    mid = (y > 1.024) & (y < 1.138) & (ax <= 0.128)
    cloth = top | bot | mid | tank_straps(x, y, z)
    # 單一 scoop：從臀部上緣一路開到上背，中間不要留橫帶，督脈要露出。
    open_y = (y >= 1.022) & (y <= 1.308)
    t = np.clip((y - 1.022) / (1.308 - 1.022), 0, 1)
    hole_hw = np.where(t < 0.78, 0.102, 0.102 - 0.050 * np.clip((t - 0.78) / 0.22, 0, 1))
    hole = (z > 0.01) & open_y & (ax <= hole_hw)
    cloth = cloth & ~hole
    neck = cloth & (z <= 0.01) & (y > 1.243) & (y < 1.262) & (ax <= 0.12)
    back_rim = cloth & (z > 0.01) & open_y & (ax >= hole_hw - 0.012) & (ax <= hole_hw + 0.016)
    lower_rim = cloth & (z > 0.01) & (y > 1.010) & (y < 1.036) & (ax < 0.11)
    upper_rim = cloth & (z > 0.01) & (y > 1.292) & (y < 1.320) & (ax < 0.09)
    leg_edge = bot & (ax > hwb - 0.012) & (y < y1b - 0.016)
    hem = neck | back_rim | lower_rim | upper_rim | leg_edge
    return cloth, hem


def style_J(x, y, z):
    top, y0t, y1t, hwt = bandeau(x, y, z)
    bot, y0b, y1b, hwb = brief(x, y, z)
    skirt = mini_skirt(x, y, z)
    cloth = top | bot | skirt
    ax = np.abs(x)
    top_edge = top & ((y > y1t - 0.012) | (y < y0t + 0.012))
    skirt_hem = skirt & (y < (0.880 - 0.020 * np.clip(ax / 0.14, 0, 1)))
    waist_edge = (bot | skirt) & (y > 1.006)
    hem = top_edge | skirt_hem | waist_edge
    return cloth, hem


# 網站只使用 E 款。其他 style_* 仍留著方便之後重烤對照，不會寫進資產。
STYLES = [
    ('E', style_E),
]


def soften_mask_edge(rgba, smooth=8.0, feather=5.0):
    """Smooth jagged 0.5 isosurface, then feather for AA (#1082). Keeps the cut."""
    from PIL import Image, ImageFilter
    R = rgba[:, :, 0]
    hard = Image.fromarray(np.where(R >= 128, 255, 0).astype(np.uint8), 'L')
    sil = hard.filter(ImageFilter.GaussianBlur(radius=smooth))
    sil_h = Image.fromarray(np.where(np.array(sil) >= 128, 255, 0).astype(np.uint8), 'L')
    soft = sil_h.filter(ImageFilter.GaussianBlur(radius=feather))
    out = rgba.copy()
    out[:, :, 0] = np.array(soft)
    return out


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


def _is_thigh_island(u):
    return (u < U_THIGH_LO) | (u > U_THIGH_HI)


def _dilate_bool(cur, radius):
    H, W = cur.shape
    shifts = ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1))
    for _ in range(radius):
        acc = np.zeros(cur.shape, np.int32)
        for dy, dx in shifts:
            y0, y1 = max(0, dy), min(H, H + dy)
            x0, x1 = max(0, dx), min(W, W + dx)
            sy0, sy1 = max(0, -dy), min(H, H - dy)
            sx0, sx1 = max(0, -dx), min(W, W - dx)
            acc[y0:y1, x0:x1] += cur[sy0:sy1, sx0:sx1]
        cur |= acc > 0
    return cur


def erase_inner_thigh_flaps(rgba, radius=5):
    """Clear cloth below the high-cut leg line, except the crotch gusset.

    This removes: inner-thigh walls below the inguinal V (any UV island),
    fabric hanging under the buttocks onto the posterior thigh, and leftover
    side-hip strips below the cut. Thigh-island leftovers can be dilated more
    because they sit far from the crotch gusset in UV; the centre island uses
    a tight radius so the perineum stays covered.
    """
    P, UV, idx = body['P'], body['UV'], body['idx']
    H, W, _ = rgba.shape
    flap_c = np.zeros((H, W), dtype=bool)
    flap_t = np.zeros((H, W), dtype=bool)
    for t in idx:
        uv = UV[t]
        pts = P[t]
        if pts[:, 1].max() < 0.70 or pts[:, 1].min() > 1.02:
            continue
        xs = uv[:, 0] * (W - 1)
        ys = uv[:, 1] * (H - 1)
        x0, x1 = int(max(0, np.floor(xs.min()))), int(min(W - 1, np.ceil(xs.max())))
        y0, y1 = int(max(0, np.floor(ys.min()))), int(min(H - 1, np.ceil(ys.max())))
        if x1 < x0 or y1 < y0:
            continue
        if rgba[y0:y1 + 1, x0:x1 + 1, 0].max() <= 0:
            continue
        den = (xs[1] - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (ys[1] - ys[0])
        if abs(den) < 1e-9:
            continue
        gx, gy = np.meshgrid(np.arange(x0, x1 + 1), np.arange(y0, y1 + 1))
        w1 = ((gx - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (gy - ys[0])) / den
        w2 = ((xs[1] - xs[0]) * (gy - ys[0]) - (gx - xs[0]) * (ys[1] - ys[0])) / den
        w0 = 1 - w1 - w2
        m = (w0 >= -0.02) & (w1 >= -0.02) & (w2 >= -0.02) & (rgba[gy, gx, 0] > 0)
        if not m.any():
            continue
        Y = w0 * pts[0, 1] + w1 * pts[1, 1] + w2 * pts[2, 1]
        X = w0 * pts[0, 0] + w1 * pts[1, 0] + w2 * pts[2, 0]
        Z = w0 * pts[0, 2] + w1 * pts[1, 2] + w2 * pts[2, 2]
        U = w0 * uv[0, 0] + w1 * uv[1, 0] + w2 * uv[2, 0]
        axp = np.abs(X)
        below = m & (Y < leg_opening_y(axp, Z)) & ~crotch_gusset(X, Y, Z)
        if not below.any():
            continue
        thigh = _is_thigh_island(U)
        if (below & thigh).any():
            flap_t[gy[below & thigh], gx[below & thigh]] = True
        if (below & ~thigh).any():
            flap_c[gy[below & ~thigh], gx[below & ~thigh]] = True
    if not (flap_c.any() or flap_t.any()):
        return rgba
    cur = _dilate_bool(flap_t.copy(), radius) | _dilate_bool(flap_c.copy(), 2)
    out = rgba.copy()
    out[cur] = 0
    return out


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
        mask[yy, xx, 0] = 255
        mask[yy, xx, 1] = 0  # no outline / edge channel
        mask[yy, xx, 2] = np.clip(sh * 255, 0, 255)
        mask[yy, xx, 3] = 255
    return erase_inner_thigh_flaps(dilate_mask(mask, 3), 5)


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
            cc = c[better]
            col = np.where(cc[:, None], cloth_col, skin_col)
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
ONLY = set(filter(None, os.environ.get('SWIM_ONLY', '').upper().split(',')))
for key, fn in STYLES:
    if ONLY and key not in ONLY:
        continue
    print('raster', key, '...')
    m = raster_style(fn)
    masks[key] = m
    union |= m[:, :, 0] > 0
    m = soften_mask_edge(m)
    Image.fromarray(m.clip(0, 255).astype(np.uint8), 'RGBA').save(
        'swim-masks/mask-%s.webp' % key.lower(), quality=95, method=6
    )
    print('  cloth px', int((m[:, :, 0] > 0).sum()), 'edge px', int((m[:, :, 1] > 0).sum()))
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
print('wrote body_skin.webp and %d masks' % len(STYLES))

# also a default A+teal preview of composited body (for write.py default, we keep skin-only)
print('done')
