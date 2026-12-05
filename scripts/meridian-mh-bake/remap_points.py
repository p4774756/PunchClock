"""#1366：換了體型／衣服之後，把現有穴位貼回新的最外層表面（皮膚、衣服、鞋、頭皮罩）。
讀 private-team-2f-acupoints.js 現有的 pts（模型座標：x, y 向上, z 面向 -Z），
由原法線方向外側 8 cm 往內打射線，取第一個命中的最外層表面；打不到或偏離超過 6 cm 就改用最近點。
輸出 <OUT>/newpts.json（{code: [[x,y,z,nx,ny,nz], ...]}）與位移統計；patch_points.py 再把它寫回 .js。
blender -b --python remap_points.py -- <OUT> <acupoints.js>
"""
import bpy, sys, json, re, math
from mathutils import Vector
from mathutils.bvhtree import BVHTree
OUT, JS = sys.argv[sys.argv.index('--') + 1:][:2]
bpy.ops.wm.open_mainfile(filepath=OUT + '/stage3.blend')
src = open(JS).read()
data = json.loads(re.search(r'ACUPOINT_DATA = (\[.*?\n\]);', src, re.S).group(1))
names = ['Human', 'Human.cloth_top', 'Human.cloth_legging', 'Human.shoes05', 'Human.hair_cap']
dg = bpy.context.evaluated_depsgraph_get()
verts, polys = [], []
for n in names:
    o = bpy.data.objects[n].evaluated_get(dg)
    me = o.to_mesh(); base = len(verts)
    verts += [o.matrix_world @ v.co for v in me.vertices]
    polys += [[base + i for i in p.vertices] for p in me.polygons]
    o.to_mesh_clear()
bvh = BVHTree.FromPolygons(verts, polys)
def o2b(v): return Vector((-v[0], v[2], v[1]))
def b2o(v): return [-v.x, v.z, v.y]
res = {}; moved = []; fallback = 0
for p in data:
    for side, v in enumerate(p['pts']):
        pos = o2b(v[:3]); n = o2b(v[3:]).normalized()
        hit = bvh.ray_cast(pos + n * 0.08, -n, 0.2)
        loc = nrm = None
        if hit[0] is not None and (hit[0] - pos).length < 0.06:
            loc, nrm = hit[0], hit[1]
        else:
            fb = bvh.find_nearest(pos, 0.15)
            if fb[0] is None:
                loc, nrm = pos, n; fallback += 1
            else:
                loc, nrm = fb[0], fb[1]; fallback += 1
        if nrm.dot(n) < 0:
            nrm = -nrm
        moved.append((loc - pos).length)
        res.setdefault(p['code'], []).append([round(c, 4) for c in b2o(loc)] + [round(c, 3) for c in b2o(nrm.normalized())])
json.dump(res, open(OUT + '/newpts.json', 'w'))
moved.sort()
print('REMAP points', len(moved), 'fallback', fallback, 'median mm', round(moved[len(moved) // 2] * 1000, 1), 'p90 mm', round(moved[int(len(moved) * .9)] * 1000, 1), 'max mm', round(moved[-1] * 1000, 1))
