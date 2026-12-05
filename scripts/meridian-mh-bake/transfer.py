import bpy, json, sys, math, os
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree
OUT=sys.argv[sys.argv.index('--')+1]
bpy.ops.wm.open_mainfile(filepath=OUT+'/stage2.blend')
old=json.load(open('oldmap.json'))
def o2b(v): return Vector((-v[0], v[2], v[1]))
def b2o(v): return [-v.x, v.z, v.y]
rig=[o for o in bpy.data.objects if o.type=='ARMATURE'][0]
dg=bpy.context.evaluated_depsgraph_get()
verts=[];polys=[]
for name in ('Human','Human.female_sportsuit01'):
  o=bpy.data.objects[name].evaluated_get(dg); me=o.to_mesh(); base=len(verts)
  verts+= [o.matrix_world@v.co for v in me.vertices]
  polys+= [[base+i for i in p.vertices] for p in me.polygons]
  o.to_mesh_clear()
bvh=BVHTree.FromPolygons(verts,polys)
B={b.name:(rig.matrix_world@b.head_local, rig.matrix_world@b.tail_local) for b in rig.data.bones}
ob=old['bones']; ex=old['extra']
M={'J_Bip_C_Hips':'pelvis','J_Bip_C_Spine':'spine_01','J_Bip_C_Chest':'spine_02','J_Bip_C_UpperChest':'spine_03','J_Bip_C_Neck':'neck_01','J_Bip_C_Head':'head'}
for s,t in (('L','l'),('R','r')):
  for a,b in (('Shoulder','clavicle'),('UpperArm','upperarm'),('LowerArm','lowerarm'),('Hand','hand'),('UpperLeg','thigh'),('LowerLeg','calf'),('Foot','foot'),('ToeBase','ball')):
    M['J_Bip_%s_%s'%(s,a)]='%s_%s'%(b,t)
  for a,b in (('Thumb','thumb'),('Index','index'),('Middle','middle'),('Ring','ring'),('Little','pinky')):
    for k in (1,2,3): M['J_Bip_%s_%s%d'%(s,a,k)]='%s_0%d_%s'%(b,k,t)
CHILD={'J_Bip_C_Hips':'J_Bip_C_Spine','J_Bip_C_Spine':'J_Bip_C_Chest','J_Bip_C_Chest':'J_Bip_C_UpperChest','J_Bip_C_UpperChest':'J_Bip_C_Neck','J_Bip_C_Neck':'J_Bip_C_Head'}
for s in 'LR':
  P='J_Bip_%s_'%s
  CHILD.update({P+'Shoulder':P+'UpperArm',P+'UpperArm':P+'LowerArm',P+'LowerArm':P+'Hand',P+'Hand':P+'Middle1',P+'UpperLeg':P+'LowerLeg',P+'LowerLeg':P+'Foot',P+'Foot':P+'ToeBase',P+'ToeBase':P+'ToeBase_end'})
  for f in ('Thumb','Index','Middle','Ring','Little'):
    CHILD.update({P+f+'1':P+f+'2',P+f+'2':P+f+'3',P+f+'3':P+f+'3_end'})
def oldseg(bn):
  H=o2b(ob[bn])
  T=o2b(ob[CHILD[bn]])
  return H,T
def newseg(bn):
  nb=M[bn]; H,T=B[nb]
  # MakeHuman spine bones: use next bone head as tail for torso chain consistency
  return H.copy(),T.copy()
# new head landmarks
eyes=bpy.data.objects['Human.high-poly'].evaluated_get(dg).to_mesh()
ew=[bpy.data.objects['Human.high-poly'].matrix_world@v.co for v in eyes.vertices]
eyeY_new=sum(v.z for v in ew)/len(ew)
hv=[v for v in verts[:len(bpy.data.objects['Human'].data.vertices)]]
headH=B['head'][0]
hum=bpy.data.objects['Human']; gi=hum.vertex_groups['head'].index
hv=[hum.matrix_world@v.co for v in hum.data.vertices if any(g.group==gi and g.weight>0.5 for g in v.groups)]
hc=(max(v.y for v in hv)+min(v.y for v in hv))/2
chin_new=min(v.z for v in hv if v.y<min(w.y for w in hv)+0.05)
headTop_new=max(v.z for v in verts if abs(v.x)<0.12 and v.z>headH.z)
print('chin',chin_new,'new head joint',headH.z,'eye',eyeY_new,'top',headTop_new,'old',ob['J_Bip_C_Head'][1],ex['eyeL'][1],ex['headTop'])
def piece(y,a0,a1,a2,b0,b1,b2):
  if y<a1: return b0+(y-a0)*(b1-b0)/(a1-a0)
  return b1+(y-a1)*(b2-b1)/(a2-a1)
def cast_out(A,d,maxd=0.35):
  # first surface leaving from inside along d
  hit=bvh.ray_cast(A,d,maxd)
  if hit[0] is None: return None
  loc,nrm,idx,dist=hit
  if nrm.dot(d)<0:  # we hit a front face => A was outside; search back toward A from far
    pass
  return loc,(nrm if nrm.dot(d)>0 else -nrm)
TORSO=('J_Bip_C_Hips','J_Bip_C_Spine','J_Bip_C_Chest','J_Bip_C_UpperChest')
res={}
bad=0
for p in old['points']:
  bn=p['bone']; x=o2b(p['x']); n=o2b(p['n']).normalized()
  if bn=='J_Bip_C_Head':
    a0,a1,a2=ex['chinY2'],ex['eyeL'][1],ex['headTop']
    b0,b1,b2=chin_new,eyeY_new,headTop_new
    yN=piece(x.z,a0,a1,a2,b0,b1,b2)
    cO=Vector((0,o2b([0,0,(ex['headFrontZ']+ex['headBackZ'])/2]).y,x.z))
    # new head center (y_bl) at that height: midpoint of front/back surface
    f=bvh.ray_cast(Vector((0,-1,yN)),Vector((0,1,0)),2); bk=bvh.ray_cast(Vector((0,1,yN)),Vector((0,-1,0)),2)
    cy=(f[0].y+bk[0].y)/2 if f[0] and bk[0] else headH.y
    A=Vector((0,cy,yN)); rad=Vector((x.x-cO.x, x.y-cO.y,0))
    if rad.length<1e-4: rad=Vector((n.x,n.y,0))
    d=(rad.normalized()*0.85+Vector((0,0,(n.z)*0.6))).normalized() if abs(n.z)>0.7 else rad.normalized()
  else:
    if bn in TORSO:
      # 軀幹整段（骨盆→頸根）一起比例對應：兩邊脊椎分節長短差很多，逐節對應會把胸口穴位擠到腰部。
      H,T=o2b(ob['J_Bip_C_Hips']),o2b(ob['J_Bip_C_Neck']); H2,T2=B['pelvis'][0].copy(),B['neck_01'][0].copy()
    else:
      H,T=oldseg(bn); H2,T2=newseg(bn)
    u=T-H; L=u.length; s=(x-H).dot(u)/(L*L); r=(x-H)-u*s
    u2=T2-H2; R=u.normalized().rotation_difference(u2.normalized())
    A=H2+u2*s; rr=R@r
    d=rr.normalized() if rr.length>1e-4 else (R@n)
    if bn.endswith(('Foot','ToeBase')) and n.z<-0.6:  # sole points: cast straight down
      A=H2+u2*s; A.z=max(A.z,0.03); d=Vector((0,0,-1))
  h=cast_out(A,d)
  if h is None:
    h=bvh.find_nearest(A+d*0.05); h=(h[0],h[1]); bad+=1
  loc,nrm=h
  res.setdefault(p['code'],{})[p['side']]=[round(c,4) for c in b2o(loc)]+[round(c,3) for c in b2o(nrm.normalized())]
print('bad',bad,'points',len(old['points']))
json.dump(res,open(OUT+'/newpts.json','w'))
# bone positions for reference (old convention)
json.dump({k:[b2o(v[0]),b2o(v[1])] for k,v in B.items()},open(OUT+'/newbones.json','w'))
