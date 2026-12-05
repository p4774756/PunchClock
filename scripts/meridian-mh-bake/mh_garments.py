"""由裸體網格長出貼身衣物（長袖短版上衣＋高腰全長內搭褲）。#1366

衣服直接從（已烘焙姿勢的）身體網格複製出來，所以骨架權重、UV 都沿用身體，不需要另外綁定；
用平面切出下擺、領口、袖口、褲口，再用 Shrinkwrap 保證離皮膚 ≥ 3 mm。授權：衍生自 MakeHuman 基礎網格（CC0）。
"""
import bpy, bmesh, math
from mathutils import Vector

ARM = ('clavicle_l', 'clavicle_r', 'upperarm_l', 'upperarm_r', 'lowerarm_l', 'lowerarm_r')
TORSO = ('pelvis', 'spine_01', 'spine_02', 'spine_03', 'neck_01')
LEG = ('thigh_l', 'thigh_r', 'calf_l', 'calf_r')

TOP_HEM_Z = 1.095      # 短版上衣下擺
NECK_P, NECK_TILT = Vector((0, -0.03, 1.395)), 0.4  # 圓領：平面通過的點、前低後高的斜率
WRIST_T = 0.94          # 袖口位置：前臂骨 head→tail 的比例
LEG_TOP_Z = 1.005      # 內搭褲高腰
ANKLE_Z = 0.115
OFFSET = 0.0032


def dominant_groups(obj):
    bones = {b.name for b in [o for o in bpy.data.objects if o.type == 'ARMATURE'][0].data.bones}
    names = {g.index: g.name for g in obj.vertex_groups if g.name in bones}
    dom = []
    for v in obj.data.vertices:
        best, bw = None, 0
        for g in v.groups:
            if g.group in names and g.weight > bw:
                best, bw = names.get(g.group), g.weight
        dom.append(best)
    return dom


_PROXY = {}
NIP_R = 0.04  # 乳頭周圍這個半徑內的網格拉平（m）


def nipple_centers(body):
    """身體 nipple 材質的面，依左右（x 正負）各取質心。"""
    bad = {i for i, m in enumerate(body.data.materials) if m and 'nipple' in m.name.lower()}
    acc = {1: [], -1: []}
    for p in body.data.polygons:
        if p.material_index in bad:
            acc[1 if p.center.x > 0 else -1].append(p.center)
    return [sum(v, Vector((0, 0, 0))) / len(v) for v in acc.values() if v]


def flatten_nipples(bm, centers, iters=40):
    """乳頭周圍的頂點做拉普拉斯平滑，把 1 cm 左右的凸點抹平（衣服才不會出現兩個圓點）。"""
    for c in centers:
        vs = [v for v in bm.verts if (v.co - c).length < NIP_R and v.co.y < c.y + 0.05]
        if not vs:
            continue
        for _ in range(iters):
            bmesh.ops.smooth_vert(bm, verts=vs, factor=0.7, use_axis_x=True, use_axis_y=True, use_axis_z=True)


def _proxy(body):
    """衣服貼回的目標＝身體本身（乳頭凸點已在 stage3 先抹平，見 flatten_nipples）。"""
    return body


def cleanup_proxy():
    if 'o' in _PROXY:
        bpy.data.objects.remove(_PROXY.pop('o'), do_unlink=True)


def extract(body, keep_fn, name):
    """複製身體，只留 keep_fn(vertex_index, dominant_group, co) 為真的頂點（連同它們組成的面）。"""
    dom = dominant_groups(body)
    me = body.data.copy()
    me.name = name
    ob = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(ob)
    ob.matrix_world = body.matrix_world.copy()
    # 複製頂點群組與骨架修改器（權重已在 mesh 內）
    for g in body.vertex_groups:
        ob.vertex_groups.new(name=g.name)
    for v in body.data.vertices:
        for g in v.groups:
            ob.vertex_groups[g.group].add([v.index], g.weight, 'REPLACE')
    bm = bmesh.new()
    bm.from_mesh(me)
    bm.verts.ensure_lookup_table()
    lay = bm.verts.layers.int.new('torso')
    for v in bm.verts:
        v[lay] = 1 if dom[v.index] in TORSO else 0
    kill = [v for v in bm.verts if not keep_fn(v.index, dom[v.index], v.co)]
    bmesh.ops.delete(bm, geom=kill, context='VERTS')
    return ob, bm


def cut_plane(bm, co, no, keep_positive=True, torso_only=False):
    lay = bm.verts.layers.int.get('torso')
    if torso_only:
        fs = [f for f in bm.faces if all(v[lay] for v in f.verts)]
        es = {e for f in fs for e in f.edges}
        vs = {v for f in fs for v in f.verts}
        geom = list(vs) + list(es) + fs
    else:
        geom = list(bm.verts) + list(bm.edges) + list(bm.faces)
    bmesh.ops.bisect_plane(bm, geom=geom, dist=1e-5, plane_co=co, plane_no=no,
                           clear_inner=keep_positive, clear_outer=not keep_positive)
    # 清掉懸空的邊與孤點
    bmesh.ops.delete(bm, geom=[e for e in bm.edges if not e.link_faces], context='EDGES')
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_edges], context='VERTS')


def smooth_boundary(bm, region_fn, iterations=5):
    bm.verts.ensure_lookup_table()
    for _ in range(iterations):
        bnd = [v for v in bm.verts if v.is_boundary and region_fn(v.co)]
        new = {}
        for v in bnd:
            nb = [e.other_vert(v) for e in v.link_edges if e.is_boundary]
            if len(nb) == 2:
                new[v] = (nb[0].co + nb[1].co) * 0.5 * 0.7 + v.co * 0.3
        for v, c in new.items():
            v.co = c


def finish(ob, bm, body, material_name, vcol_fn, smooth_iter=6):
    # 孤立的小塊（切割後殘留的島）移除，只留最大一塊
    bm.faces.ensure_lookup_table()
    seen, islands = set(), []
    for f in bm.faces:
        if f.index in seen:
            continue
        stack, isl = [f], []
        seen.add(f.index)
        while stack:
            c = stack.pop()
            isl.append(c)
            for e in c.edges:
                for n in e.link_faces:
                    if n.index not in seen:
                        seen.add(n.index)
                        stack.append(n)
        islands.append(isl)
    islands.sort(key=len, reverse=True)
    for isl in islands[1:]:
        # 與最大塊同一件衣服的左右袖／褲管是分開的島：面數夠大就保留
        if len(isl) < 150:
            bmesh.ops.delete(bm, geom=isl, context='FACES')
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_faces], context='VERTS')
    bm.to_mesh(ob.data)
    bm.free()
    ob.data.update()
    # 平滑（抹掉肚臍、膝蓋等細節）再貼回身體外 OFFSET
    bpy.context.view_layer.objects.active = ob
    m1 = ob.modifiers.new('sm', 'SMOOTH')
    m1.factor = 0.5
    m1.iterations = smooth_iter
    bpy.ops.object.modifier_apply(modifier=m1.name)
    m2 = ob.modifiers.new('sw', 'SHRINKWRAP')
    m2.target = _proxy(body)
    m2.wrap_method = 'NEAREST_SURFACEPOINT'
    m2.wrap_mode = 'OUTSIDE_SURFACE'
    m2.offset = OFFSET
    bpy.ops.object.modifier_apply(modifier=m2.name)
    m3 = ob.modifiers.new('sm2', 'SMOOTH')
    m3.factor = 0.3
    m3.iterations = 2
    bpy.ops.object.modifier_apply(modifier=m3.name)
    m4 = ob.modifiers.new('sw2', 'SHRINKWRAP')
    m4.target = _proxy(body)
    m4.wrap_method = 'NEAREST_SURFACEPOINT'
    m4.wrap_mode = 'OUTSIDE_SURFACE'
    m4.offset = OFFSET
    bpy.ops.object.modifier_apply(modifier=m4.name)
    # 材質與頂點色（下擺／袖口／腰帶的折邊）
    mat = bpy.data.materials.new(material_name)
    mat.diffuse_color = (0.12, 0.07, 0.05, 1) if 'HAIR' in material_name else (0.70, 0.49, 0.50, 1)
    for p in ob.data.polygons:
        p.material_index = 0
    ob.data.materials.clear()
    ob.data.materials.append(mat)
    ca = ob.data.color_attributes.new('Col', 'FLOAT_COLOR', 'POINT')
    for i, v in enumerate(ob.data.vertices):
        c = vcol_fn(v.co)
        ca.data[i].color = (c, c, c, 1)
    for p in ob.data.polygons:
        p.use_smooth = True
    ob.modifiers.clear()
    am = ob.modifiers.new('Armature', 'ARMATURE')
    am.object = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]
    ob.parent = None
    # 重新計算法線朝外
    bm2 = bmesh.new(); bm2.from_mesh(ob.data); bmesh.ops.recalc_face_normals(bm2, faces=bm2.faces); bm2.to_mesh(ob.data); bm2.free()


def build_garments(body, rig):
    B = {b.name: (rig.matrix_world @ b.head_local, rig.matrix_world @ b.tail_local) for b in rig.data.bones}
    # --- 上衣
    def keep_top(i, g, co):
        if g in ARM:
            return co.z > 0.7  # 手腕以下不要（手）
        if g in TORSO:
            return co.z >= TOP_HEM_Z - 0.02
        return False
    ob, bm = extract(body, keep_top, 'Human.cloth_top')
    cut_plane(bm, Vector((0, 0, TOP_HEM_Z)), Vector((0, 0, 1)), True, torso_only=True)
    # 圓領：前低後高的斜面（領口落在頸根；比肩線稍高，才不會變成一字領）。
    cut_plane(bm, NECK_P, Vector((0, -NECK_TILT, 1)).normalized(), False)
    smooth_boundary(bm, lambda co: co.z > 1.3 and abs(co.x) < 0.12, 3)
    for s in 'lr':
        H, T = B['lowerarm_' + s]
        pt = H + (T - H) * WRIST_T
        cut_plane(bm, pt, (T - H).normalized(), False)  # 保留手腕以上（朝肩膀那側）
    hemz, wr = TOP_HEM_Z, {}
    for s in 'lr':
        H, T = B['lowerarm_' + s]
        wr[s] = (H + (T - H) * WRIST_T, (T - H).normalized())

    def vc_top(co):
        c = 1.0
        if co.z < hemz + 0.012:
            c = 0.9
        for s in 'lr':
            pt, d = wr[s]
            if (co - pt).dot(d) > -0.028 and (co - pt).dot(d) < 0.01 and co.x * (1 if s == 'l' else -1) > 0.1:
                c = 0.9
        return c
    finish(ob, bm, body, 'MH_CLOTH_top', vc_top)
    top = ob
    # --- 內搭褲
    def keep_leg(i, g, co):
        if g in LEG or (g and g.startswith(('foot', 'ball'))):
            return co.z > ANKLE_Z - 0.03
        if g in ('pelvis', 'spine_01'):
            return co.z <= LEG_TOP_Z + 0.03
        return False
    ob, bm = extract(body, keep_leg, 'Human.cloth_legging')
    cut_plane(bm, Vector((0, 0, LEG_TOP_Z)), Vector((0, 0, 1)), False)  # 保留下方
    cut_plane(bm, Vector((0, 0, ANKLE_Z)), Vector((0, 0, 1)), True)
    legz = LEG_TOP_Z

    def vc_leg(co):
        if co.z > legz - 0.045:
            return 0.88
        if co.z < ANKLE_Z + 0.012:
            return 0.9
        return 1.0
    finish(ob, bm, body, 'MH_CLOTH_legging', vc_leg)
    return top, ob


def trim_shoes(shoe, z=0.1):
    """MakeHuman 的 shoes05 連著一截襪筒；只留鞋子本體（z 以下），襪筒由內搭褲取代。"""
    bm = bmesh.new()
    bm.from_mesh(shoe.data)
    # 鞋與世界座標同尺度（物件矩陣為單位）
    geom = list(bm.verts) + list(bm.edges) + list(bm.faces)
    bmesh.ops.bisect_plane(bm, geom=geom, dist=1e-5, plane_co=Vector((0, 0, z)), plane_no=Vector((0, 0, 1)), clear_inner=False, clear_outer=True)
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_faces], context='VERTS')
    bm.to_mesh(shoe.data)
    bm.free()
    shoe.data.update()
