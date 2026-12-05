"""#1366：把頭頸部三角形的 UV 與 3D 位置、材質、眼睛中心倒成 npz，給 skin_paint.py 畫妝用。
blender -b --python skin_uvdump.py -- <OUT>"""
import bpy, sys, numpy as np
OUT = sys.argv[sys.argv.index('--') + 1]
bpy.ops.wm.open_mainfile(filepath=OUT + '/stage3.blend')
dg = bpy.context.evaluated_depsgraph_get()
H = bpy.data.objects['Human'].evaluated_get(dg)
me = H.to_mesh()
uv = me.uv_layers.active.data
P, U, M = [], [], []
for poly in me.polygons:
    vs = list(poly.vertices)
    if min(me.vertices[v].co.z for v in vs) < 1.36:
        continue
    loops = list(poly.loop_indices)
    mat = H.material_slots[poly.material_index].name if poly.material_index < len(H.material_slots) else ''
    for a in range(1, len(vs) - 1):
        for k in (0, a, a + 1):
            P.append(tuple(H.matrix_world @ me.vertices[vs[k]].co))
            U.append(tuple(uv[loops[k]].uv))
        M.append(2 if 'lips' in mat else 1 if 'ears' in mat else 0)
eo = bpy.data.objects['Human.high-poly'].evaluated_get(dg)
em = eo.to_mesh()
ev = np.array([tuple(eo.matrix_world @ v.co) for v in em.vertices])
_l = ev[ev[:, 0] > 0]; _r = ev[ev[:, 0] < 0]
eyeL = (_l.min(0) + _l.max(0)) / 2; eyeR = (_r.min(0) + _r.max(0)) / 2  # 外框中心＝球心（平均值會被前面密集的虹膜頂點拉偏）
# 眼球三角形（給 skin_paint.py 依 3D 角度畫動漫虹膜）
euv = em.uv_layers.active.data
EP, EU = [], []
for poly in em.polygons:
    vs = list(poly.vertices); loops = list(poly.loop_indices)
    for a in range(1, len(vs) - 1):
        for k in (0, a, a + 1):
            EP.append(tuple(eo.matrix_world @ em.vertices[vs[k]].co)); EU.append(tuple(euv[loops[k]].uv))
np.savez(OUT + '/eye_uv.npz', P=np.array(EP, np.float32).reshape(-1, 3, 3), U=np.array(EU, np.float32).reshape(-1, 3, 2))
np.savez(OUT + '/head_uv.npz', P=np.array(P, np.float32).reshape(-1, 3, 3), U=np.array(U, np.float32).reshape(-1, 3, 2), M=np.array(M, np.int8), eyeL=eyeL, eyeR=eyeR)
print('UVDUMP tris', len(M), 'eyes', eyeL, eyeR)
