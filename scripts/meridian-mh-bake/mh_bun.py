"""#1299 接續：把 long01 長髮換成包頭＋髮簪，身體／臉／衣服完全不動。
從既有的 stage2.blend（手臂放下的靜止姿勢）起步，刪掉 Human.long01，
建出：
  - Human.bun01：髮殼（頭髮往上梳、後腦勺蓋住、後頸露出一點）＋後腦中高包頭＋臉旁幾綹軟髮
  - Human.hairpin：穿過包頭的細木簪，一端一顆小玉珠
權重全部綁在 head 骨，八段錦轉頭時跟著走。
貼圖沿用 long01_diffuse（同一套 CC0 頭髮材質，前端再乘深褐）。
授權：髮型與髮簪由本腳本程序生成（隨 repo，CC0）；long01 貼圖仍是 MakeHuman 系統素材包 CC0。

blender -b --python mh_bun.py -- <OUT>
"""
import bpy, bmesh, math, os, sys
from mathutils import Vector, Matrix, Quaternion, noise
from mathutils.bvhtree import BVHTree

OUT = sys.argv[sys.argv.index('--') + 1]
bpy.ops.wm.open_mainfile(filepath=OUT + '/stage2.blend')

body = bpy.data.objects['Human']
rig = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]

# stage2 是從原烘焙目錄拷來的，貼圖路徑是相對路徑，在這邊會找不到；改回 MPFB 資料夾的絕對路徑。
DATA = os.path.expanduser("~/.config/blender/4.2/extensions/.user/user_default/mpfb/data")
need = {}
for dp, _, fs in os.walk(DATA):
    for f in fs:
        need.setdefault(f, os.path.join(dp, f))
for img in bpy.data.images:
    fn = os.path.basename(img.filepath or img.name)
    if fn in need:
        img.filepath = need[fn]
        img.reload()
        print("IMG", fn, tuple(img.size))

old = bpy.data.objects.get('Human.long01')
if old:
    me_old = old.data
    bpy.data.objects.remove(old, do_unlink=True)
    # 材質與貼圖留著給新頭髮用
else:
    me_old = None


def smooth(a, b, x):
    t = max(0.0, min(1.0, (x - a) / (b - a)))
    return t * t * (3 - 2 * t)


# --- 量測頭部 ---
dg = bpy.context.evaluated_depsgraph_get()
eo = body.evaluated_get(dg)
me = eo.to_mesh()
vs = [eo.matrix_world @ v.co for v in me.vertices]
eo.to_mesh_clear()
TOP = max(v.z for v in vs)
sk = [v for v in vs if v.z > TOP - 0.08 and abs(v.x) < 0.14]
C = Vector((0.0, (min(v.y for v in sk) + max(v.y for v in sk)) / 2, TOP - 0.09))
FRONT_Y = min(v.y for v in vs if v.z > TOP - 0.12)
BACK_Y = max(v.y for v in vs if v.z > TOP - 0.12)
print('HEAD top', round(TOP, 3), 'c', tuple(round(x, 3) for x in C), 'front', round(FRONT_Y, 3), 'back', round(BACK_Y, 3))


def dirvec(th, ph):
    # th：從 +Z 往下的極角；ph=0 朝 -Y（臉）
    return Vector((math.sin(th) * math.sin(ph), -math.sin(th) * math.cos(ph), math.cos(th)))


def world_bvh(objs):
    dg = bpy.context.evaluated_depsgraph_get()
    verts, polys = [], []
    for o in objs:
        ev = o.evaluated_get(dg)
        m = ev.to_mesh()
        base = len(verts)
        verts += [ev.matrix_world @ v.co for v in m.vertices]
        polys += [[base + i for i in p.vertices] for p in m.polygons]
        ev.to_mesh_clear()
    return BVHTree.FromPolygons(verts, polys)


bvh = world_bvh([body])


def surf(th, ph, h=0.007):
    d = dirvec(th, ph)
    hit = bvh.ray_cast(C, d, 0.3)
    if hit[0] is None:
        return C + d * 0.1, d
    loc, nrm = hit[0], hit[1]
    if nrm.dot(d) < 0:
        nrm = -nrm
    return loc + nrm * h, nrm


def hairline_th(ph):
    """包頭自然髮際：額中央略高（中分往後梳），鬢角繞過耳後，後腦勺蓋住、後頸露出一點。
    回傳從頭頂往下的極角。背部軀幹的膀胱經、督脈仍完全露出。"""
    a = abs(math.degrees(ph))
    # 0° 額、90° 耳、180° 後腦
    pts = [
        (0, 71),     # 額中央略高（中分往後梳）
        (18, 75),
        (32, 82),    # 覆蓋額角
        (48, 90),    # 太陽穴不要空一大塊
        (65, 102),   # 耳前鬢角
        (88, 110),   # 耳際，頭髮繞過耳後
        (110, 122),
        (145, 130),
        (180, 134),  # 後頸自然髮際（頭骨蓋住，脖子露出）
    ]
    for (a0, t0), (a1, t1) in zip(pts, pts[1:]):
        if a <= a1:
            u = 0.0 if a1 == a0 else (a - a0) / (a1 - a0)
            u = u * u * (3 - 2 * u)
            return math.radians(t0 + (t1 - t0) * u)
    return math.radians(pts[-1][1])


# ---------- 髮殼 ----------
def build_cap():
    NU, NV = 56, 18
    verts, faces, uvs = [], [], []
    bun_th, bun_ph = math.radians(48), math.pi
    for j in range(NV + 1):
        fj = j / NV  # 0＝頭頂，1＝髮際
        for i in range(NU):
            ph = 2 * math.pi * i / NU - math.pi  # -π…π，0 在臉
            th_line = hairline_th(ph)
            # 髮際輕微起伏，避免一條死直線
            wig = 0.0
            if fj > 0.82:
                # 後面可以多一點起伏；前面保持圓潤，避免額際鋸齒
                back = 0.5 + 0.5 * (1 - math.cos(abs(ph)))  # 0 at face, 1 at back
                wig = (math.radians(0.6 + 1.2 * back) * math.sin(ph * 7.0)
                       + math.radians(0.35 * back) * math.sin(ph * 15.0))
                wig *= (fj - 0.82) / 0.18
            th = th_line * (0.03 + 0.97 * fj) + wig
            dph = abs((ph - bun_ph + math.pi) % (2 * math.pi) - math.pi)
            db = math.hypot(th - bun_th, dph * 0.45)
            gather = math.exp(-db * 3.2)
            mid = math.sin(math.pi * min(1.0, fj * 1.05))
            h = 0.0055 + 0.0075 * mid * (1 - 0.45 * gather) + 0.004 * gather
            # 中分溝：從額往頭頂，靠近包頭時淡掉
            part = math.exp(-(ph / 0.08) ** 2) * (1 - fj * 0.3) * (1 - gather)
            h *= (1 - 0.42 * part)
            p, n = surf(th, ph, h)
            # 往包頭梳的流向（沿頭皮切向微移），中分處不移
            if part < 0.85 and 0.04 < fj < 0.96:
                target, _ = surf(bun_th, bun_ph, 0.004)
                to_bun = target - p
                to_bun = to_bun - n * to_bun.dot(n)
                if to_bun.length > 1e-6:
                    p = p + to_bun.normalized() * (0.0035 * (1 - gather) * (1 - part) * mid)
            # 中分往左右分開一點
            if part > 0.05:
                side = Vector((1, 0, 0))
                side = side - n * side.dot(n)
                if side.length > 1e-6:
                    sgn = 1.0 if ph >= 0 else -1.0
                    p = p + side.normalized() * (0.0011 * sgn * part)
            verts.append(p)
            # 髮根在髮際、中段朝頭頂／包頭；U 以中分鏡射，前後都連續（避免後腦一條接縫）
            u = 0.08 + (abs(ph) / math.pi) * 0.34
            v = 0.96 - 0.30 * (1 - fj)
            uvs.append((u, v))
    for j in range(NV):
        for i in range(NU):
            a = j * NU + i
            b = j * NU + (i + 1) % NU
            faces.append((a, b, b + NU, a + NU))
    return verts, faces, uvs


# ---------- 包頭（後腦中高的扁球，帶一圈螺旋紋） ----------
def build_bun():
    # 後腦中高：極角約 35°、方位 180°（+Y）
    th_b, ph_b = math.radians(48), math.pi
    root, nrm = surf(th_b, ph_b, 0.004)
    ax = nrm.normalized()
    # 再往外推，讓包頭大部分在頭後面，不要高出頭頂太多（托天時手在頭頂上方）
    bun_r = 0.038
    center = root + ax * (bun_r * 0.55)
    # 限制最高點不超過 TOP + 1.2 cm
    if (center.z + bun_r * 0.75) > TOP + 0.012:
        center.z = TOP + 0.012 - bun_r * 0.75
    print('BUN center', tuple(round(x, 3) for x in center), 'r', bun_r, 'top', round(center.z + bun_r * 0.75, 3))

    e1 = Vector((1, 0, 0))
    e1 = (e1 - ax * e1.dot(ax)).normalized()
    e2 = ax.cross(e1)
    NU, NV = 28, 16
    verts, faces, uvs = [], [], []
    for j in range(NV + 1):
        lat = -math.pi / 2 + math.pi * j / NV
        for i in range(NU):
            lon = 2 * math.pi * i / NU
            # 螺旋束髮的凹凸
            groove = 1 + 0.07 * math.sin(6 * lon + 4 * lat) * math.cos(lat)
            # 略扁（沿軸壓扁），貼後腦那側再扁一點
            flat = 0.78 if math.sin(lat) < 0 else 0.88
            d = e1 * (math.cos(lat) * math.cos(lon)) + e2 * (math.cos(lat) * math.sin(lon)) + ax * (math.sin(lat) * flat)
            verts.append(center + d * (bun_r * groove))
            # 用 long01 中段（有髮絲紋、沒有髮尾）
            uvs.append((0.08 + (i / NU) * 0.36, 0.55 + 0.28 * (j / NV)))
    for j in range(NV):
        for i in range(NU):
            a = j * NU + i
            b = j * NU + (i + 1) % NU
            faces.append((a, b, b + NU, a + NU))

    # 從髮殼收到包頭的「束」（短圓錐，看起來是頭髮被束起來的）
    stem_r0, stem_r1 = 0.028, 0.016
    stem_h = 0.018
    stem_base = root - ax * 0.002
    NS, NR = 6, 16
    base_i = len(verts)
    for j in range(NS + 1):
        f = j / NS
        rr = stem_r0 * (1 - f) + stem_r1 * f
        p0 = stem_base + ax * (stem_h * f)
        for i in range(NR):
            a = 2 * math.pi * i / NR
            rad = e1 * math.cos(a) + e2 * math.sin(a)
            verts.append(p0 + rad * rr)
            uvs.append((0.08 + (i / NR) * 0.36, 0.70 + 0.12 * f))
    for j in range(NS):
        for i in range(NR):
            a = base_i + j * NR + i
            b = base_i + j * NR + (i + 1) % NR
            faces.append((a, b, b + NR, a + NR))
    return verts, faces, uvs, center, ax, bun_r


# ---------- 臉旁軟髮（從鬢角垂到頰側，略離開頭皮；不當瀏海） ----------
def build_strands():
    verts, faces, uvs = [], [], []
    # (phi0, phi1, th1, width, lift0, lift1)；起點極角用該方位的髮際，避免在髮殼上鼓包。
    plan = [
        (46, 30, 122, 0.013, 0.007, 0.016),
        (60, 48, 118, 0.011, 0.007, 0.014),
        (78, 70, 114, 0.009, 0.006, 0.012),
        (-46, -30, 122, 0.013, 0.007, 0.016),
        (-60, -48, 118, 0.011, 0.007, 0.014),
        (-78, -70, 114, 0.009, 0.006, 0.012),
    ]
    K = 14
    for ph0, ph1, th1, w0, lift0, lift1 in plan:
        th0 = math.degrees(hairline_th(math.radians(ph0))) + 1.0
        P, N = [], []
        for k in range(K + 1):
            f = k / K
            ff = f * f * (3 - 2 * f)
            th = th0 + (th1 - th0) * ff
            ph = ph0 + (ph1 - ph0) * ff
            lift = lift0 + (lift1 - lift0) * ff
            p, n = surf(math.radians(th), math.radians(ph), lift)
            # 越往下略往臉前方、外側離開，看起來是垂著而不是貼皮；幅度保持很小以免再飛起來
            p = p + Vector((math.copysign(0.0016, ph0) * ff, -0.0022 * ff, -0.0004 * ff))
            P.append(p); N.append(n)
        base = len(verts)
        for i, (p, n) in enumerate(zip(P, N)):
            f = i / K
            t = (P[min(i + 1, K)] - P[max(i - 1, 0)]).normalized()
            b = t.cross(n)
            if b.length < 1e-6:
                b = Vector((1, 0, 0))
            b = b.normalized()
            ww = w0 * (0.95 + 0.05 * smooth(0, 0.15, f)) * (1 - 0.85 * smooth(0.5, 1.0, f))
            if i == K:
                ww = 0.0005
            verts.append(p - b * ww / 2)
            verts.append(p + b * ww / 2)
            uvs.append((0.10, 0.95 - 0.40 * f))
            uvs.append((0.22, 0.95 - 0.40 * f))
        for i in range(K):
            a = base + 2 * i
            faces.append((a, a + 1, a + 3, a + 2))
    return verts, faces, uvs



def to_object(parts, name, mat_name, rig, alpha=True):
    verts, faces, uvs = [], [], []
    for v, f, u in parts:
        b = len(verts)
        verts += v
        uvs += u
        faces += [tuple(b + i for i in ff) for ff in f]
    me = bpy.data.meshes.new(name)
    me.from_pydata([tuple(v) for v in verts], [], faces)
    me.update()
    uvl = me.uv_layers.new(name='UVMap')
    for pl in me.polygons:
        for li, vi in zip(pl.loop_indices, pl.vertices):
            uvl.data[li].uv = uvs[vi]
    ob = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(ob)
    bm = bmesh.new(); bm.from_mesh(me)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me); bm.free()
    for p in me.polygons:
        p.use_smooth = True
    mat = bpy.data.materials.get(mat_name) or bpy.data.materials.new(mat_name)
    # 沿用 long01 的貼圖
    src = bpy.data.materials.get('Human.long01')
    if src and src.node_tree:
        img = next((n.image for n in src.node_tree.nodes if n.type == 'TEX_IMAGE' and n.image), None)
        if img:
            mat.use_nodes = True
            nt = mat.node_tree
            for n in list(nt.nodes):
                nt.nodes.remove(n)
            tex = nt.nodes.new('ShaderNodeTexImage'); tex.image = img; tex.location = (0, 0)
            bsdf = nt.nodes.new('ShaderNodeBsdfPrincipled'); bsdf.location = (250, 0)
            out = nt.nodes.new('ShaderNodeOutputMaterial'); out.location = (500, 0)
            nt.links.new(tex.outputs['Color'], bsdf.inputs['Base Color'])
            if 'Alpha' in tex.outputs and alpha:
                nt.links.new(tex.outputs['Alpha'], bsdf.inputs['Alpha'])
            nt.links.new(bsdf.outputs['BSDF'], out.inputs['Surface'])
            mat.blend_method = 'CLIP' if alpha else 'OPAQUE'
    me.materials.append(mat)
    g = ob.vertex_groups.new(name='head')
    g.add(list(range(len(me.vertices))), 1.0, 'REPLACE')
    am = ob.modifiers.new('Armature', 'ARMATURE')
    am.object = rig
    return ob


# ---------- 髮簪：細木棍穿過包頭，一端小玉珠＋一小圈 ----------
def build_hairpin(center, ax, bun_r):
    # 簪身沿左右（近似 X），略前傾、略上揚，穿過包頭中心
    side = Vector((1, 0, 0))
    side = (side - ax * side.dot(ax)).normalized()
    up = ax.cross(side).normalized()
    direction = (side * 0.92 + up * 0.18 + ax * 0.12).normalized()
    length = 0.088
    radius = 0.0022
    mid = center + ax * 0.004
    verts, faces, uvs = [], [], []
    # 圓柱
    NU, NV = 10, 16
    e1 = direction
    e2 = (Vector((0, 0, 1)) if abs(e1.z) < 0.9 else Vector((0, 1, 0)))
    e2 = e1.cross(e2).normalized()
    e3 = e1.cross(e2)
    base = 0
    for j in range(NV + 1):
        f = j / NV
        p0 = mid + e1 * (length * (f - 0.5))
        for i in range(NU):
            a = 2 * math.pi * i / NU
            verts.append(p0 + (e2 * math.cos(a) + e3 * math.sin(a)) * radius)
            uvs.append((i / NU, f))
    for j in range(NV):
        for i in range(NU):
            a = j * NU + i
            b = j * NU + (i + 1) % NU
            faces.append((a, b, b + NU, a + NU))
    # 兩端封口
    for end in (0, 1):
        cidx = len(verts)
        p0 = mid + e1 * (length * (end - 0.5))
        verts.append(p0 + e1 * (0.001 if end else -0.001)); uvs.append((0.5, end))
        ring = end * NV * NU
        for i in range(NU):
            i0 = ring + i
            i1 = ring + (i + 1) % NU
            faces.append((cidx, i0, i1) if end else (cidx, i1, i0))
    wood = (verts, faces, uvs)

    # 玉珠在 +X 那端（略露出包頭）
    tip = mid + e1 * (length * 0.5 + 0.004)
    jv, jf, ju = [], [], []
    NU, NV = 12, 8
    jr = 0.0055
    for j in range(NV + 1):
        lat = -math.pi / 2 + math.pi * j / NV
        for i in range(NU):
            lon = 2 * math.pi * i / NU
            d = e1 * math.sin(lat) + e2 * (math.cos(lat) * math.cos(lon)) + e3 * (math.cos(lat) * math.sin(lon))
            jv.append(tip + d * jr)
            ju.append((i / NU, j / NV))
    for j in range(NV):
        for i in range(NU):
            a = j * NU + i
            b = j * NU + (i + 1) % NU
            jf.append((a, b, b + NU, a + NU))
    # 珠子下面一小圈金屬托
    rv, rf, ru = [], [], []
    R, rr, NT, NS = 0.0048, 0.0012, 14, 6
    ring_c = tip - e1 * (jr * 0.55)
    for i in range(NT):
        a = 2 * math.pi * i / NT
        rad = e2 * math.cos(a) + e3 * math.sin(a)
        for j in range(NS):
            b = 2 * math.pi * j / NS
            rv.append(ring_c + rad * (R + rr * math.cos(b)) + e1 * (rr * math.sin(b)))
            ru.append((i / NT, j / NS))
    for i in range(NT):
        for j in range(NS):
            a0 = i * NS + j
            a1 = i * NS + (j + 1) % NS
            b0 = ((i + 1) % NT) * NS + j
            b1 = ((i + 1) % NT) * NS + (j + 1) % NS
            rf.append((a0, b0, b1, a1))
    return wood, (jv, jf, ju), (rv, rf, ru)


def to_pin_object(parts_and_mats, name, rig):
    """parts_and_mats: [(verts, faces, uvs, mat_name, rgba)]"""
    me = bpy.data.meshes.new(name)
    verts, faces, uvs, slots = [], [], [], []
    for v, f, u, mat_name, rgba in parts_and_mats:
        b = len(verts)
        verts += v
        uvs += u
        faces += [tuple(b + i for i in ff) for ff in f]
        slots.append((len(faces), mat_name, rgba))
    me.from_pydata([tuple(p) for p in verts], [], faces)
    me.update()
    uvl = me.uv_layers.new(name='UVMap')
    for pl in me.polygons:
        for li, vi in zip(pl.loop_indices, pl.vertices):
            uvl.data[li].uv = uvs[vi]
    # 材質
    seen = {}
    for _, mat_name, rgba in slots:
        if mat_name in seen:
            continue
        mat = bpy.data.materials.new(mat_name)
        mat.use_nodes = True
        bsdf = next(n for n in mat.node_tree.nodes if n.type == 'BSDF_PRINCIPLED')
        bsdf.inputs['Base Color'].default_value = rgba
        if 'Metallic' in bsdf.inputs:
            bsdf.inputs['Metallic'].default_value = 0.15 if 'jade' in mat_name else (0.7 if 'ring' in mat_name else 0.05)
        if 'Roughness' in bsdf.inputs:
            bsdf.inputs['Roughness'].default_value = 0.25 if 'jade' in mat_name else (0.35 if 'ring' in mat_name else 0.55)
        mat.diffuse_color = rgba
        me.materials.append(mat)
        seen[mat_name] = len(me.materials) - 1
    # 指定每個面的材質（依累積面數）
    start = 0
    for end, mat_name, _ in slots:
        idx = seen[mat_name]
        for pi in range(start, end):
            me.polygons[pi].material_index = idx
        start = end
    ob = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(ob)
    bm = bmesh.new(); bm.from_mesh(me)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me); bm.free()
    for p in me.polygons:
        p.use_smooth = True
    g = ob.vertex_groups.new(name='head')
    g.add(list(range(len(me.vertices))), 1.0, 'REPLACE')
    am = ob.modifiers.new('Armature', 'ARMATURE')
    am.object = rig
    return ob


cap = build_cap()
bun_v, bun_f, bun_u, bun_c, bun_ax, bun_r = build_bun()
strands = build_strands()
hair = to_object([cap, (bun_v, bun_f, bun_u), strands], 'Human.bun01', 'Human.bun01', rig, alpha=True)
wood, jade, ring = build_hairpin(bun_c, bun_ax, bun_r)
pin = to_pin_object([
    (*wood, 'Human.hairpin.wood', (0.18, 0.10, 0.06, 1)),
    (*jade, 'Human.hairpin.jade', (0.45, 0.68, 0.55, 1)),
    (*ring, 'Human.hairpin.ring', (0.75, 0.68, 0.38, 1)),
], 'Human.hairpin', rig)
print('bun verts', len(hair.data.vertices), 'pin verts', len(pin.data.vertices))
bpy.ops.wm.save_as_mainfile(filepath=OUT + '/stage3.blend')
