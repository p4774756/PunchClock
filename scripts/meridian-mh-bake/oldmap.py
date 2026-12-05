import json,math,re,numpy as np
from glb import GLB
from rig import globals_
g=GLB('anime-assistant.glb'); j=g.j
names={n.get('name'):i for i,n in enumerate(j['nodes'])}
def rotz(d):
  a=math.radians(d); M=np.eye(4); M[:3,:3]=[[math.cos(a),-math.sin(a),0],[math.sin(a),math.cos(a),0],[0,0,1]]; return M
extra={names['J_Bip_L_UpperArm']:rotz(68), names['J_Bip_R_UpperArm']:rotz(-68),
       names['J_Bip_L_LowerArm']:rotz(6), names['J_Bip_R_LowerArm']:rotz(-6)}
G1=globals_(j,extra)
par={}
for i,n in enumerate(j['nodes']):
  for c in n.get('children',[]): par[c]=i
nm=[n.get('name') or '' for n in j['nodes']]
def bip(i):
  while i is not None and not (nm[i].startswith('J_Bip') and not nm[i].endswith('_end')): i=par.get(i)
  return i
P=[];W=[];Jn=[]
for n in j['nodes']:
  if 'mesh' not in n: continue
  s=j['skins'][n['skin']]; ibm=g.acc(s['inverseBindMatrices']).reshape(-1,4,4).transpose(0,2,1)
  JM=np.array([G1[jn]@ibm[k] for k,jn in enumerate(s['joints'])])
  mesh=j['meshes'][n['mesh']]; a=mesh['primitives'][0]['attributes']
  pos=g.acc(a['POSITION']).astype(float); J=g.acc(a['JOINTS_0']).astype(int); Wt=g.acc(a['WEIGHTS_0']).astype(float); Wt/=Wt.sum(1,keepdims=True)
  keep=np.zeros(len(pos),bool)
  for pr in mesh['primitives']:
    if 'SKIN' in j['materials'][pr['material']]['name']: keep[np.unique(g.acc(pr['indices']))]=True
  M=np.einsum('vk,vkab->vab',Wt,JM[J]); Pp=np.einsum('vab,vb->va',M[:,:3,:3],pos)+M[:,:3,3]
  P.append(Pp[keep]); W.append(Wt[keep]); Jn.append(np.array(s['joints'])[J[keep]])
P=np.concatenate(P);W=np.concatenate(W);Jn=np.concatenate(Jn)
src=open('../../server/src/main/resources/public/js/private-team-2f-acupoints.js').read()
data=json.loads(re.search(r'ACUPOINT_DATA = (\[.*?\n\]);',src,re.S).group(1))
bones={nm[i]:G1[i][:3,3].tolist() for i in range(len(nm)) if nm[i].startswith('J_Bip')}
out=[]
for p in data:
  for side,v in enumerate(p['pts']):
    x=np.array(v[:3]); d=np.linalg.norm(P-x,axis=1); k=d.argmin()
    acc={}
    for jj,ww in zip(Jn[k],W[k]):
      b=bip(int(jj)); acc[b]=acc.get(b,0)+ww
    b=max(acc,key=acc.get)
    out.append(dict(code=p['code'],side=side,bone=nm[b],x=v[:3],n=v[3:],dist=float(d[k])))
json.dump(dict(points=out,bones=bones),open('oldmap.json','w'))
from collections import Counter
print(len(out), Counter(o['bone'] for o in out).most_common(40)); print('maxdist',max(o['dist'] for o in out))
# extras: head top & eye center from all face/hair-less meshes
ext={}
for n in j['nodes']:
  if 'mesh' not in n: continue
  mesh=j['meshes'][n['mesh']]; a=mesh['primitives'][0]['attributes']; pos=g.acc(a['POSITION']).astype(float)
  for pr in mesh['primitives']:
    mn=j['materials'][pr['material']]['name']; idx=np.unique(g.acc(pr['indices']))
    if 'EyeWhite' in mn:
      e=pos[idx]; ext['eyeL']=e[e[:,0]<0].mean(0).tolist(); ext['eyeR']=e[e[:,0]>0].mean(0).tolist()
    if 'Face_00_SKIN' in mn: ext['faceTop']=float(pos[idx][:,1].max()); ext['chinY']=float(pos[idx][:,1].min()); ext['faceFrontZ']=float(pos[idx][:,2].min())
d=json.load(open('oldmap.json')); d['extra']=ext; json.dump(d,open('oldmap.json','w')); print(ext)
hid=names['J_Bip_C_Head']
dom=Jn[np.arange(len(W)),W.argmax(1)]
hp=P[dom==hid]; d['extra']['headTop']=float(hp[:,1].max()); d['extra']['headFrontZ']=float(hp[:,2].min()); d['extra']['headBackZ']=float(hp[:,2].max()); d['extra']['headHalfW']=float(np.abs(hp[:,0]).max())
json.dump(d,open('oldmap.json','w')); print(d['extra'])
fr=hp[hp[:,2]<-0.06]; d['extra']['chinY2']=float(fr[:,1].min()); json.dump(d,open('oldmap.json','w')); print('chin',d['extra']['chinY2'])
