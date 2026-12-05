"""程序式動漫髮型（動漫試作）：頭髮全部往上綁成高丸子頭，背部經絡（膀胱經、督脈）不會被遮住。

- 頭皮罩：從頭部網格切出髮線以上的面，外推約 1 cm、磨圓，當「髮殼」；UV 以丸子頭方向為極點，
  髮絲紋路朝丸子頭收攏，貼圖帶一圈「天使光圈」高光（hair_tex.py）。
- 瀏海與鬢角：一片片實心的尖頭髮束（菱形截面的細長體），沿額頭／臉側往下，動漫常見的 M 形瀏海。
- 丸子頭：頭頂偏後的扁球，表面有纏繞紋，加一圈玫瑰粉髮圈。
- 權重：全部綁在 head 骨，八段錦動作時跟著頭動。
授權：全部由本腳本程序生成（隨 repo，CC0）。
"""
import bpy, bmesh, math, random
from mathutils import Vector
from mathutils.bvhtree import BVHTree
import mh_garments

SKULL_C = Vector((0.0, -0.035, 1.553))  # build_hair() 依實際頭部量測後覆寫
TOP_Z = [1.62]
N_SEG = 16
SEED = 20261205
BUN_DIR = [Vector((0, 0.55, 0.835)).normalized()]  # 丸子頭方向（從顱骨中心看：頭頂偏後）


def smoothstep(a, b, x):
    t = max(0.0, min(1.0, (x - a) / (b - a)))
    return t * t * (3 - 2 * t)


def world_bvh(objs):
    dg = bpy.context.evaluated_depsgraph_get()
    verts, polys = [], []
    for o in objs:
        eo = o.evaluated_get(dg)
        me = eo.to_mesh()
        base = len(verts)
        verts += [eo.matrix_world @ v.co for v in me.vertices]
        polys += [[base + i for i in p.vertices] for p in me.polygons]
        eo.to_mesh_clear()
    return BVHTree.FromPolygons(verts, polys)


def dirvec(theta, phi):
    return Vector((math.sin(theta) * math.sin(phi), -math.sin(theta) * math.cos(phi), math.cos(theta)))


def measure_head(body):
    """依實際頭部量測頭頂高度與顱骨中心（身體目標改了也不必手調常數）。"""
    dg = bpy.context.evaluated_depsgraph_get()
    eo = body.evaluated_get(dg)
    me = eo.to_mesh()
    vs = [eo.matrix_world @ v.co for v in me.vertices]
    eo.to_mesh_clear()
    top = max(v.z for v in vs)
    sk = [v for v in vs if v.z > top - 0.05 and abs(v.x) < 0.12]
    SKULL_C.x = 0.0
    SKULL_C.y = (min(v.y for v in sk) + max(v.y for v in sk)) / 2
    SKULL_C.z = top - 0.09
    TOP_Z[0] = top
    print('HEAD top', round(top, 3), 'skull c', tuple(round(c, 3) for c in SKULL_C))


def hairline_z(phi):
    a = abs(math.degrees(phi))
    T = TOP_Z[0]
    pts = [(0, T - 0.043), (45, T - 0.050), (70, T - 0.062), (90, T - 0.085), (110, T - 0.125), (140, T - 0.155), (180, T - 0.18)]
    for (a0, z0), (a1, z1) in zip(pts, pts[1:]):
        if a <= a1:
            return z0 + (z1 - z0) * (a - a0) / (a1 - a0)
    return pts[-1][1]


def phi_of(co):
    return math.atan2(co.x, -(co.y - SKULL_C.y))


def build_cap(body, rig, thickness=0.0095):
    def keep(i, g, co):
        return g == 'head' and co.z > hairline_z(phi_of(co)) - 0.012
    ob, bm = mh_garments.extract(body, keep, 'Human.hair_cap')
    mh_garments.cut_plane(bm, Vector((0, 0, TOP_Z[0] - 0.3)), Vector((0, 0, 1)), True)
    # 髮線：依 φ 變化的高度不是平面，以頂點再濾一次並磨順
    bm.verts.ensure_lookup_table()
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if v.co.z < hairline_z(phi_of(v.co)) - 0.003], context='VERTS')
    mh_garments.smooth_boundary(bm, lambda co: True, 4)
    # 去掉小島
    mh_garments.finish(ob, bm, body, 'MH_HAIR_cap', lambda co: 1.0, smooth_iter=2)
    # finish() 用 OFFSET=3.2 mm；頭皮罩要厚一點
    m = ob.modifiers.new('sw', 'SHRINKWRAP')
    m.target = body
    m.wrap_method = 'NEAREST_SURFACEPOINT'
    m.wrap_mode = 'OUTSIDE_SURFACE'
    m.offset = thickness
    bpy.context.view_layer.objects.active = ob
    ob.modifiers.remove(ob.modifiers['Armature']) if 'Armature' in ob.modifiers else None
    bpy.ops.object.modifier_apply(modifier=m.name)
    am = ob.modifiers.new('Armature', 'ARMATURE')
    am.object = rig
    # 圓盤 UV：u,v = 0.5 + 0.5*ρ*(cosφ', sinφ')，ρ=θ/θmax（無縫、髮絲由頭頂放射）
    me = ob.data
    uv = me.uv_layers.get('UVMap') or me.uv_layers.new(name='UVMap')
    for loop in me.loops:
        co = (me.vertices[loop.vertex_index].co - SKULL_C).normalized()
        ax = BUN_DIR[0]
        th = math.acos(max(-1, min(1, co.dot(ax))))
        e1 = Vector((1, 0, 0)); e2 = ax.cross(e1).normalized()
        ph = math.atan2(co.dot(e2), co.dot(e1))
        rho = min(1.0, th / math.radians(150))
        uv.data[loop.index].uv = (0.5 + 0.5 * rho * math.cos(ph), 0.5 + 0.5 * rho * math.sin(ph))
    return ob


def resample(pts, nrms, n):
    # 依弧長取 n+1 點
    d = [0.0]
    for a, b in zip(pts, pts[1:]):
        d.append(d[-1] + (b - a).length)
    L = d[-1]
    res_p, res_n = [], []
    j = 0
    for k in range(n + 1):
        x = L * k / n
        while j < len(d) - 2 and d[j + 1] < x:
            j += 1
        u = (x - d[j]) / max(d[j + 1] - d[j], 1e-9)
        res_p.append(pts[j].lerp(pts[j + 1], u))
        res_n.append(nrms[j].lerp(nrms[j + 1], u).normalized())
    return res_p, res_n, L



def eye_centers():
    dg = bpy.context.evaluated_depsgraph_get()
    eo = bpy.data.objects['Human.high-poly'].evaluated_get(dg)
    me = eo.to_mesh()
    vs = [eo.matrix_world @ v.co for v in me.vertices]
    eo.to_mesh_clear()
    L = [v for v in vs if v.x > 0]
    c = sum(L, Vector()) / len(L)
    return c  # 左眼中心（右眼 x 取負）


def surf(bvh, th, ph, h):
    d = dirvec(th, ph)
    r = bvh.ray_cast(SKULL_C, d, 0.3)
    if r[0] is None:
        return SKULL_C + d * 0.1, d
    n = r[1] if r[1].dot(d) > 0 else -r[1]
    return r[0] + n * h, n


def push_out(bvh, p, n, clear):
    loc, nn, _, dist = bvh.find_nearest(p)
    if loc is None:
        return p
    v = p - loc
    if v.length < clear:
        dirn = v.normalized() if v.length > 1e-6 else n
        return loc + dirn * clear
    return p


def blade_mesh(paths, name, mat_name, rig):
    """paths: [(點列, 外法線列, 根寬, 厚度)] → 菱形截面、尖頭的實心髮束。"""
    verts, faces, uvs = [], [], []
    for P, Nn, w0, th in paths:
        K = len(P)
        base = len(verts)
        for i in range(K):
            f = i / (K - 1)
            t = (P[min(i + 1, K - 1)] - P[max(i - 1, 0)]).normalized()
            n = (Nn[i] - t * Nn[i].dot(t)).normalized()
            b = t.cross(n).normalized()
            w = w0 * (0.85 + 0.15 * smoothstep(0, 0.15, f)) * (1 - f) ** 0.85
            tk = th * (1 - 0.6 * f)
            if i == K - 1:
                w = 0.0004; tk = 0.0003
            c = P[i]
            for k, q in enumerate((c - b * w / 2, c + n * tk, c + b * w / 2, c - n * tk * 0.35)):
                verts.append(q); uvs.append((k / 4.0 + 0.02, f))
        for i in range(K - 1):
            for k in range(4):
                a0 = base + 4 * i + k; a1 = base + 4 * i + (k + 1) % 4
                faces.append((a0, a1, a1 + 4, a0 + 4))
        faces.append(tuple(base + k for k in (3, 2, 1, 0)))
    return verts, faces, uvs


def sphere_bun(center, axis, r):
    """丸子頭：沿 axis 的扁球，表面纏繞紋（凹凸）。"""
    verts, faces, uvs = [], [], []
    ax = axis.normalized()
    e1 = Vector((1, 0, 0)); e1 = (e1 - ax * e1.dot(ax)).normalized(); e2 = ax.cross(e1)
    NU, NV = 28, 14
    for j in range(NV + 1):
        lat = -math.pi / 2 + math.pi * j / NV
        for i in range(NU):
            lon = 2 * math.pi * i / NU
            groove = 1 + 0.06 * math.sin(5 * lon + 7 * lat) * math.cos(lat)
            rr = r * groove
            d = e1 * (math.cos(lat) * math.cos(lon)) + e2 * (math.cos(lat) * math.sin(lon)) + ax * (math.sin(lat) * 0.82)
            verts.append(center + d * rr); uvs.append((i / NU, j / NV))
    for j in range(NV):
        for i in range(NU):
            a = j * NU + i; b = j * NU + (i + 1) % NU
            faces.append((a, b, b + NU, a + NU))
    return verts, faces, uvs


def torus(center, axis, R, rr):
    verts, faces, uvs = [], [], []
    ax = axis.normalized()
    e1 = Vector((1, 0, 0)); e1 = (e1 - ax * e1.dot(ax)).normalized(); e2 = ax.cross(e1)
    NU, NV = 24, 8
    for i in range(NU):
        a = 2 * math.pi * i / NU
        rad = e1 * math.cos(a) + e2 * math.sin(a)
        for j in range(NV):
            b = 2 * math.pi * j / NV
            verts.append(center + rad * (R + rr * math.cos(b)) + ax * (rr * math.sin(b))); uvs.append((i / NU, j / NV))
    for i in range(NU):
        for j in range(NV):
            a0 = i * NV + j; a1 = i * NV + (j + 1) % NV; b0 = ((i + 1) % NU) * NV + j; b1 = ((i + 1) % NU) * NV + (j + 1) % NV
            faces.append((a0, b0, b1, a1))
    return verts, faces, uvs


def to_object(parts, name, mat_name, color, rig):
    verts, faces, uvs = [], [], []
    for v, f, u in parts:
        b = len(verts)
        verts += v; uvs += u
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
    mat = bpy.data.materials.new(mat_name)
    mat.diffuse_color = color
    me.materials.append(mat)
    g = ob.vertex_groups.new(name='head')
    g.add(list(range(len(me.vertices))), 1.0, 'REPLACE')
    am = ob.modifiers.new('Armature', 'ARMATURE')
    am.object = rig
    return ob


def bang_path(bvh, phi0, th0, tip_z, curl, h0=0.012, h1=0.005, K=14):
    # 先沿頭骨往下找到 z 低於 tip_z 的 θ
    th_end = th0
    while th_end < math.radians(135):
        p, _ = surf(bvh, th_end, phi0 + curl, h1)
        if p.z < tip_z:
            break
        th_end += math.radians(1.0)
    P, N = [], []
    for i in range(K):
        f = i / (K - 1)
        ff = f ** 0.85
        p, n = surf(bvh, th0 + (th_end - th0) * ff, phi0 + curl * ff, h0 + (h1 - h0) * ff)
        P.append(p); N.append(n)
    return P, N


def lock_path(bvh, phi0, th0, z_leave, z_end, sgn, K=18):
    P, N = [], []
    th = th0
    while th < math.radians(130):
        p, n = surf(bvh, th, phi0, 0.009)
        P.append(p); N.append(n)
        if p.z < z_leave:
            break
        th += math.radians(5)
    p = P[-1].copy(); n = N[-1]
    step = 0.012
    while p.z > z_end:
        f = (z_leave - p.z) / max(z_leave - z_end, 1e-6)
        p = p + Vector((-sgn * 0.12 * f * step, -0.18 * step, -step))
        p = push_out(bvh, p, n, 0.008)
        P.append(p.copy()); N.append(Vector((sgn * 0.7, -0.7, 0)).normalized())
    # 重取樣成 K 點
    rp, rn, L = resample(P, N, K)
    return rp, rn


def build_hair(body, rig):
    measure_head(body)
    T = TOP_Z[0]
    eye = eye_centers()
    ez = eye.z
    print('EYE', tuple(round(c, 4) for c in eye))
    cap = build_cap(body, rig)
    bvh = world_bvh([body])
    # --- 瀏海：中間短到眉上、兩側較長（M 形），每束微微往外撥
    bangs = []
    plan = [(-54, 0.010), (-42, 0.006), (-30, 0.020), (-18, 0.014), (-6, 0.024), (6, 0.017), (17, 0.025), (29, 0.013), (41, 0.007), (53, 0.011)]
    for k, (ph, dz) in enumerate(plan):
        side = abs(ph) / 54.0
        tip = ez + dz - 0.012 * side ** 2 - 0.006
        curl = math.radians(6 if ph > 0 else -6) * (0.4 + side)
        P, N = bang_path(bvh, math.radians(ph), math.radians(14 + 10 * side), tip, curl)
        bangs.append((P, N, 0.034 - 0.006 * side, 0.0045))
    # --- 鬢角兩束（臉側垂到下巴附近）
    for sgn in (1, -1):
        for ph, w, zend in ((74, 0.030, ez - 0.075), (88, 0.026, ez - 0.055)):
            P, N = lock_path(bvh, math.radians(sgn * ph), math.radians(42), ez - 0.005, zend, sgn)
            bangs.append((P, N, w, 0.005))
    blades = blade_mesh(bangs, 'Human.hair_main', 'MH_HAIR_main', rig)
    # --- 丸子頭＋髮圈
    ax = BUN_DIR[0]
    th_b = math.acos(ax.z); ph_b = math.atan2(ax.x, -ax.y)
    sp, sn = surf(bvh, th_b, ph_b, 0.0)
    bun_r = 0.043
    bun = sphere_bun(sp + sn * (bun_r * 0.72), sn, bun_r)
    tie = torus(sp + sn * 0.012, sn, 0.024, 0.0065)
    hair = to_object([blades, bun], 'Human.hair_main', 'MH_HAIR_main', (0.12, 0.07, 0.05, 1), rig)
    tieo = to_object([tie], 'Human.hair_tie', 'MH_HAIR_tie', (0.6, 0.3, 0.32, 1), rig)
    print('anime hair: bangs', len(bangs), 'verts', len(hair.data.vertices), 'bun at', tuple(round(c, 3) for c in sp))
    return cap, hair, tieo
