import bpy, os, sys, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import importlib
OUT = sys.argv[sys.argv.index('--')+1]
bpy.ops.wm.open_mainfile(filepath=OUT+'/stage2.blend')
import mh_garments; importlib.reload(mh_garments)
rig = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]
body = bpy.data.objects['Human']
# 動漫大眼（動漫試作）：以兩眼球心為中心，把眼睛一帶（眼球、眼瞼、睫毛、眉毛）放大——直向放大較多，
# 外圍平滑衰減到 0，鼻樑與臉頰不受影響。
from mathutils import Vector
_eo = bpy.data.objects['Human.high-poly']
_ev = [_eo.matrix_world @ v.co for v in _eo.data.vertices]
_cs = []
for _sg in (1, -1):
    _s = [v for v in _ev if v.x * _sg > 0]
    _cs.append(Vector([(min(v[i] for v in _s) + max(v[i] for v in _s)) / 2 for i in range(3)]))
SX, SZ, SY = 1.3, 1.65, 1.0
SZ_DOWN = 1.12  # 下半部少放大，否則下眼瞼被撐成眼袋
R_IN, R_OUT = 0.019, 0.034
def _enlarge(obj):
    mw = obj.matrix_world; mi = mw.inverted()
    for v in obj.data.vertices:
        p = mw @ v.co
        c = _cs[0] if p.x > 0 else _cs[1]
        d = p - c
        r = ((d.x / 1.0) ** 2 + (d.z / 1.15) ** 2 + (d.y / 1.6) ** 2) ** 0.5
        if r >= R_OUT:
            continue
        t = 1.0 if r <= R_IN else 1 - mh_garments_smooth((r - R_IN) / (R_OUT - R_IN))
        sz = SZ if d.z > 0 else SZ_DOWN
        np_ = c + Vector((d.x * (1 + (SX - 1) * t), d.y * (1 + (SY - 1) * t), d.z * (1 + (sz - 1) * t)))
        v.co = mi @ np_
    obj.data.update()
def mh_garments_smooth(x):
    x = max(0.0, min(1.0, x)); return x * x * (3 - 2 * x)
for _n in ('Human', 'Human.high-poly', 'Human.eyelashes01', 'Human.eyebrow001'):
    _enlarge(bpy.data.objects[_n])
# 眉毛再往上提一點（大眼之後眉眼距太近），大多藏在瀏海下
_br = bpy.data.objects['Human.eyebrow001']
for v in _br.data.vertices:
    v.co = _br.matrix_world.inverted() @ ((_br.matrix_world @ v.co) + Vector((0, 0, 0.005)))
_br.data.update()
print('eyes enlarged', [tuple(round(x, 4) for x in c) for c in _cs])
# 先把身體上的乳頭凸點抹平（衣服由身體收縮出來，不然會出現兩個圓點）
import bmesh
_c = mh_garments.nipple_centers(body)
_bm = bmesh.new(); _bm.from_mesh(body.data)
mh_garments.flatten_nipples(_bm, _c)
_bm.to_mesh(body.data); _bm.free(); body.data.update()
top, leg = mh_garments.build_garments(body, rig)
# 上衣底下的胸前身體面刪掉（看不到；乳頭／乳暈的凸點就不會穿出衣服，也省面數）
_bm = bmesh.new(); _bm.from_mesh(body.data)
_dead = [f for f in _bm.faces if abs(f.calc_center_median().x) < 0.17 and 1.12 < f.calc_center_median().z < 1.33 and f.calc_center_median().y < -0.03]
bmesh.ops.delete(_bm, geom=_dead, context='FACES')
bmesh.ops.delete(_bm, geom=[v for v in _bm.verts if not v.link_faces], context='VERTS')
_bm.to_mesh(body.data); _bm.free(); body.data.update()
print('body faces under top removed', len(_dead))
mh_garments.trim_shoes(bpy.data.objects['Human.shoes05'])
print('garments', len(top.data.vertices), len(leg.data.vertices))
try:
    import mh_hair; importlib.reload(mh_hair)
    mh_hair.build_hair(body, rig)
except ImportError:
    print('no hair module yet')
mh_garments.cleanup_proxy()
# 眼球：MakeHuman 的高模眼睛前面還有一層「角膜殼」，UV 全擠在貼圖角落的藍點，靠透明材質才看得出虹膜；
# glTF 沒有那層透明材質，所以整個眼睛會變成藍白色。直接刪掉角膜殼的面，露出下面的虹膜和眼白。
import bmesh
eye = bpy.data.objects['Human.high-poly']
bm = bmesh.new(); bm.from_mesh(eye.data); uvl = bm.loops.layers.uv.active
dead = [f for f in bm.faces if all((l[uvl].uv - __import__('mathutils').Vector((0.934, 0.069))).length < 0.06 for l in f.loops)]
bmesh.ops.delete(bm, geom=dead, context='FACES'); bm.to_mesh(eye.data); bm.free()
print('cornea faces removed', len(dead))
bpy.ops.wm.save_as_mainfile(filepath=OUT+'/stage3.blend')
