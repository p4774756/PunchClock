import bpy, os, sys, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import importlib
OUT = sys.argv[sys.argv.index('--')+1]
bpy.ops.wm.open_mainfile(filepath=OUT+'/stage2.blend')
import mh_garments; importlib.reload(mh_garments)
rig = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]
body = bpy.data.objects['Human']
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
