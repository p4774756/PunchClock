"""程序式長髮：頭皮罩＋髮片（hair cards）。#1366

- 頭皮罩：從頭部網格切出髮線以上的面，外推 6 mm，當底層（不透明、徑向髮絲貼圖）。
- 髮片：~150 條沿頭骨滑下、依重力與身體碰撞披下來的緞帶，帶波浪、疊三層；貼圖是程序生成的「一束髮絲」alpha 圖（hair_tex.py）。
- 背後那幾束（落在背上的）獨立成 hair_back 網格，鏡頭轉到背面時只淡化它，頭皮罩與前面／側邊的髮片不透明。
- 權重：頭骨／頸／上背脊骨依高度混合，八段錦動作時頭髮跟著動。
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


def build_cap(body, rig, thickness=0.0065):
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
        co = me.vertices[loop.vertex_index].co - SKULL_C
        th = math.acos(max(-1, min(1, co.z / max(co.length, 1e-6))))
        ph = math.atan2(co.x, -co.y)
        rho = min(1.0, th / math.radians(112))
        uv.data[loop.index].uv = (0.5 + 0.5 * rho * math.cos(ph), 0.5 + 0.5 * rho * math.sin(ph))
    return ob


def make_card(bvh, rng, layer, kind):
    """回傳 (中心線點, 法線, 末端 z)。kind: back / side / front / lock"""
    # 髮根
    if kind == 'front':
        phi0 = math.radians(rng.uniform(-48, 48)); th0 = math.radians(rng.uniform(8, 30))
    elif kind == 'lock':
        sgn = rng.choice((-1, 1)); phi0 = math.radians(sgn * rng.uniform(62, 80)); th0 = math.radians(rng.uniform(55, 70))
    elif kind == 'side':
        sgn = rng.choice((-1, 1)); phi0 = math.radians(sgn * rng.uniform(55, 118)); th0 = math.radians(rng.uniform(22, 70))
    else:
        phi0 = math.radians(rng.uniform(-180, 180)); th0 = math.radians(rng.uniform(40, 82))
        if abs(phi0) < math.radians(110):
            phi0 = math.copysign(math.radians(rng.uniform(112, 180)), phi0)
    d0 = dirvec(th0, phi0)
    hit = bvh.ray_cast(SKULL_C, d0, 0.3)
    if hit[0] is None:
        return None
    loc, nrm = hit[0], hit[1]
    if nrm.dot(d0) < 0:
        nrm = -nrm
    h0 = 0.0065 + layer * 0.0022 + rng.uniform(0, 0.002)
    p = loc + nrm * h0
    # 初速：沿頭骨往下（θ 增加）
    t = Vector((math.cos(th0) * math.sin(phi0), -math.cos(th0) * math.cos(phi0), -math.sin(th0))).normalized()
    side_sign = 1 if phi0 >= 0 else -1
    if kind == 'front':
        side_sign = 1 if (phi0 - math.radians(rng.uniform(-8, 8))) >= 0 else -1
    def skull_pt(th, ph, hh):
        d = dirvec(th, ph)
        r = bvh.ray_cast(SKULL_C, d, 0.3)
        if r[0] is None:
            return SKULL_C + d * 0.1
        nn = r[1] if r[1].dot(d) > 0 else -r[1]
        return r[0] + nn * hh
    ssg = side_sign
    wps = []
    if kind == 'front':
        wps = [skull_pt(math.radians(69), ssg * math.radians(rng.uniform(34, 58)), h0 + 0.004),
               skull_pt(math.radians(80), ssg * math.radians(rng.uniform(84, 100)), h0 + 0.004),
               skull_pt(math.radians(84), ssg * math.radians(rng.uniform(112, 130)), h0 + 0.004)]
    elif kind == 'side':
        wps = [skull_pt(math.radians(84), ssg * math.radians(rng.uniform(108, 130)), h0 + 0.004)]
    elif kind == 'lock':
        wps = [skull_pt(math.radians(78), ssg * math.radians(74), h0 + 0.004), Vector((ssg * 0.104, -0.072, 1.455))]
    z_end = {'back': rng.uniform(1.08, 1.26), 'side': rng.uniform(1.18, 1.32), 'front': rng.uniform(1.20, 1.32), 'lock': rng.uniform(1.30, 1.36)}[kind]
    wave_amp = rng.uniform(0.006, 0.013)
    wave_len = rng.uniform(0.15, 0.22)
    psi = 4.0 * phi0 + rng.uniform(-0.6, 0.6)
    ds = 0.01
    pts = [p]
    nrms = [nrm.copy()]
    ss = [0.0]
    s = 0.0
    n_out = nrm.copy()
    for step in range(120):
        # steering（單位：每公尺轉動量）
        g = Vector((0, 0, -1)) * (14.0 if s > 0.04 else 4.0)
        sweep = Vector((0, 0, 0))
        if kind == 'front':
            sweep = Vector((0.0, 0.0, 0.0))
        ybias = Vector((0, 0, 0))
        if kind == 'lock':
            ybias = Vector((0, -1, 0)) * 5.0 * smoothstep(0.05, 0.12, s)
        elif kind in ('side', 'back'):
            ybias = Vector((0, 1, 0)) * 3.0 * smoothstep(0.08, 0.2, s)
        att = (-n_out * 7.0) if (s > 0.03 and not wps) else Vector((0, 0, 0))
        if wps:
            to = (wps[0] - p)
            if to.length < 0.022:
                wps.pop(0)
            else:
                t = (t * 0.6 + to.normalized() * 0.4).normalized()
            g = g * 0.3
            sweep = Vector((0, 0, 0))
        t = (t + (g + sweep + ybias + att) * ds).normalized()
        p_try = p + t * ds
        # 離開皮膚時的蓬度：越長越往外鼓一點
        h = h0 + 0.007 * smoothstep(0.1, 0.45, s)
        near = bvh.find_nearest(p_try, 0.25)
        if near[0] is not None:
            q, qn = near[0], near[1]
            dsg = (p_try - q).dot(qn)
            if dsg < h:
                p_try = q + qn * h
            n_out = (n_out * 0.6 + qn * 0.4).normalized()
        step_v = p_try - p
        if step_v.length > 1e-6:
            t = step_v.normalized()
        p = p_try
        s += ds
        pts.append(p.copy()); nrms.append(n_out.copy()); ss.append(s)
        if p.z < z_end and s > 0.1:
            break
    if len(pts) < 8:
        return None
    # 波浪（只加在最終位置，不進入積分狀態）
    out = []
    L = ss[-1]
    for i, (pp, nn, s_) in enumerate(zip(pts, nrms, ss)):
        tt = (pts[min(i + 1, len(pts) - 1)] - pts[max(i - 1, 0)]).normalized()
        b = tt.cross(nn).normalized()
        a = wave_amp * smoothstep(0.06, 0.3, s_) * (0.6 + 0.4 * s_ / max(L, 1e-6))
        q = pp + b * a * math.sin(2 * math.pi * s_ / wave_len + psi)
        near = bvh.find_nearest(q, 0.2)
        if near[0] is not None:
            qq, qn = near[0], near[1]
            if (q - qq).dot(qn) < h0:
                q = qq + qn * h0
        out.append(q)
    return out, nrms, ss, z_end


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


def build_cards(body, rig, objs_for_bvh):
    rng = random.Random(SEED)
    bvh = world_bvh(objs_for_bvh)
    plan = []
    plan += [('back', 0)] * 46 + [('back', 1)] * 34 + [('back', 2)] * 20
    plan += [('side', 0)] * 22 + [('side', 1)] * 16
    plan += [('front', 0)] * 20 + [('front', 1)] * 10
    plan += [('lock', 1)] * 4
    cards = []
    for kind, layer in plan:
        r = make_card(bvh, rng, layer, kind)
        if r is None:
            continue
        pts, nrms, ss, z_end = r
        rp, rn, L = resample(pts, nrms, N_SEG)
        w0 = rng.uniform(0.050, 0.075) if kind != 'lock' else rng.uniform(0.035, 0.05)
        endp = rp[-1]
        is_back = (endp.y > -0.035 and endp.z < 1.4 and kind in ('back', 'side'))
        cards.append(dict(kind=kind, layer=layer, p=rp, n=rn, L=L, w=w0, back=is_back, var=rng.randrange(4)))
    return cards


def cards_to_object(cards, name, rig, material_name, back):
    me = bpy.data.meshes.new(name)
    verts, faces, uvs = [], [], []
    for c in cards:
        P, Nn, L, w = c['p'], c['n'], c['L'], c['w']
        base = len(verts)
        for i, (p, n) in enumerate(zip(P, Nn)):
            tt = (P[min(i + 1, len(P) - 1)] - P[max(i - 1, 0)]).normalized()
            b = tt.cross(n).normalized()
            f = i / (len(P) - 1)
            ww = w * (0.8 + 0.2 * smoothstep(0.0, 0.12, f)) * (1 - 0.72 * smoothstep(0.62, 1.0, f))
            verts.append(p - b * ww / 2)
            verts.append(p + b * ww / 2)
            u0 = c['var'] / 4.0
            uvs.append((u0 + 0.004, f)); uvs.append((u0 + 0.25 - 0.004, f))
        for i in range(len(P) - 1):
            a = base + 2 * i
            faces.append((a, a + 1, a + 3, a + 2))
    me.from_pydata([tuple(v) for v in verts], [], faces)
    me.update()
    uvl = me.uv_layers.new(name='UVMap')
    li = 0
    for pl in me.polygons:
        for vi in pl.vertices:
            uvl.data[li].uv = uvs[vi]
            li += 1
    ob = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(ob)
    # 面朝外：以到身體軸的方向為準
    bm = bmesh.new(); bm.from_mesh(me)
    for f in bm.faces:
        c = f.calc_center_median()
        out = Vector((c.x, c.y - SKULL_C.y, 0)).normalized() if c.z > 1.45 else Vector((c.x, c.y + 0.0, 0)).normalized()
        if c.z < 1.45:
            out = Vector((c.x * 0.3, c.y - 0.0, 0)) if abs(c.y) > 0.01 else Vector((0, 1, 0))
            out = out.normalized()
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me); bm.free()
    for p in me.polygons:
        p.use_smooth = True
    mat = bpy.data.materials.new(material_name)
    mat.diffuse_color = (0.12, 0.07, 0.05, 1)
    me.materials.append(mat)
    # 權重
    names = ['head', 'neck_01', 'spine_03', 'spine_02']
    vg = {n: ob.vertex_groups.new(name=n) for n in names}
    for i, v in enumerate(me.vertices):
        z = v.co.z
        t = max(0.0, min(1.0, (1.47 - z) / (1.47 - 1.22)))
        t2 = max(0.0, min(1.0, (1.26 - z) / 0.12))
        wh = 1 - t
        wn = t * (1 - t) * 0.0
        ws3 = t * (1 - t2)
        ws2 = t * t2
        for n, wv in (('head', wh), ('spine_03', ws3), ('spine_02', ws2)):
            if wv > 1e-4:
                vg[n].add([i], wv, 'REPLACE')
    am = ob.modifiers.new('Armature', 'ARMATURE')
    am.object = rig
    return ob


def build_hair(body, rig):
    measure_head(body)
    cap = build_cap(body, rig)
    top = bpy.data.objects.get('Human.cloth_top')
    cards = build_cards(body, rig, [body] + ([top] if top else []))
    main = [c for c in cards if not c['back']]
    back = [c for c in cards if c['back']]
    print('hair cards', len(cards), 'main', len(main), 'back', len(back))
    m = cards_to_object(main, 'Human.hair_main', rig, 'MH_HAIR_main', False)
    b = cards_to_object(back, 'Human.hair_back', rig, 'MH_HAIR_back', True)
    # 頭皮罩權重：全部給 head
    cap.vertex_groups.clear() if False else None
    return cap, m, b
